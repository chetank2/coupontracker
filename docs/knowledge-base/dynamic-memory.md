# Dynamic Memory

This file captures dated project lessons, recent fixes, device observations,
and branch-specific decisions. For stable rules, use [Static Memory](static-memory.md).

Use [Knowledge Base Contract](knowledge-base-contract.md) to decide what belongs
here. Dynamic memory should capture dated fixes, commit summaries, device/logcat
observations, failed approaches, regression tests added, installed APK evidence,
known current bugs, and open follow-ups.

## 2026-12-18 · Labelled expiry dates with an attached clock

- Incident — A coupon with a supported numeric or full English month expiry lost its date when a clock followed it.
- First loss — ExpiryDateExtractor returned 31 December 2026 in both regression tests. CandidateExpiryResolutionPolicy.resolve returned null instead of 23:59 for each example. The pre-fix policy run failed these two of ten tests.
- Root cause — Both the timestamp refinement and the action-boundary review hint reparsed the printed day using only an abbreviated month.
- Secondary first loss — The real hyphen control 31-12-2026 returned 0037-06-15 before the policy ran because a lenient ISO pattern tried a two-digit year and rolled day 2026 forward. ExpiryDateExtractor now owns strict complete day-first hyphen tokens before the common pattern loops, including date-only input. Tests cover labelled, captured and direct values, ISO, leap days and invalid rollover.
- Why missed — The previous numeric test supplied a date without a clock. The attached-clock tests used abbreviated months. Neither tested the handoff from the real extractor with these formats.
- Prevention added — The candidate policy owns strict printed-day validation. Both clock paths now share day-first formats and retain the single-clock and unique-offset checks. The worker still requires the matching instant and source span for a review hint. Tests exercise the real handoff, unsupported formats, mismatches, rolled dates, unrelated evidence, daylight saving and action boundaries.
- Remaining prevention gap — The extractor still depends on device locale. Other formats can still reach the legacy lenient parser. Missing or mismatched days stay unresolved. This change does not test OCR on a phone or modify the signed 1.1.30 release.

## 2026-12-17 · Consistent expiry countdown for Indus 1.1.30

- Incident — A coupon dated December 20 showed three days left in Vault and two in Details on December 17.
- First loss — Details formatted a saved date using complete elapsed 24-hour intervals. It also suppressed badges beyond the seven-day warning threshold.
- Root cause — Vault and Details used different day arithmetic and the Details warning was also its display gate.
- Why missed — The earlier tests checked reminder and history behavior without comparing countdowns near midnight or outside the warning window.
- Prevention added — Reuse Vault's dated badge text and calendar-day calculation. Details passes one instant for state, warning and badge. DateFormatterTest exercises fixed local times, exact expiry, absent dates, daylight saving and seven versus eight days. CouponDetailComposeTest covers the ticket at three and eight days, Used, Expired and absent dates.
- Remaining prevention gap — Rendering reflects the instant sampled on composition. This change adds no timer to refresh a screen left open across midnight. Parsing, stored dates and reminders are unchanged.

## 2026-12-17 · Indus universal APK compatibility

- Incident — An APK named universal excluded ARMv7 and x86_64 and included ARM64 libraries unsafe on 16 KiB devices.
- First loss — The Gradle default picked an ARM64-only llama.cpp bridge before splitting APKs.
- Root cause — Legacy prebuilts and older dependencies used 4 KiB pages. Even with 64 KiB segment alignment, parts of tess-two put read-only relocation data and writable data on one 16 KiB page.
- Why missed — Signing, ZIP alignment and a standard emulator could all pass while native loading failed.
- Prevention added — The default build uses the dynamic JNI bridge, current bundled ML Kit and CameraX binaries, LiteRT and a flexible-page rebuild of pinned tess-two 9.1.0 JNI with NDK r27. Run `python3 scripts/check_indus_apk.py <universal.apk>` with ANDROID_HOME set before submission. It rejects the original signed APK and checks ABI coverage, ELF machine, load and RELRO boundaries, dependencies and ZIP alignment. Four focused tests cover valid and unsafe layouts.
- Remaining prevention gap — Static checks cannot prove model or camera behavior. Test the release on actual 16 KiB and 4 KiB devices. LiteRT-LM only ships for 64-bit targets. The legacy GGUF opt-in build remains ARM64-only and unsuitable for this release. No extraction or automatic-save rules changed.

## 2026-12-17 · Optional image verification setup

- Files changed — ModelImportViewModel, ModelSetupPresentation, SettingsScreen, model settings tests and Indus optional Gemma spec revision 1.
- Incident and why — Indus reported a confusing model prompt and failed self-test. The historical APK and its exact failure are unconfirmed.
- First loss — Settings set the check flag before reading runtime health without guaranteeing a terminal UI state on exceptions.
- Root cause — A returned failure was handled, but a thrown probe, control read or preference write could escape. Download progress was posted by detached jobs and the restricted-download hint implied retrying the same request would grant access.
- Follow-up — The real publisher refusal mentions a .task file. Earlier tests shortened the refusal, obscuring that file guidance won over access guidance. ModelSetupPresentation now prioritizes the publisher refusal. ModelSetupPresentationTest covers the full response and a local file error. ModelImportViewModelGemmaSetupTest checks stale switch actions and preference exceptions after retry.
- Why previous checks missed it — A successful check on an existing model skips restricted first downloads. Presentation tests supplied settled states.
- Prevention added — Reserve setup synchronously, scope progress to the operation, clear busy flags on exit and report secure-setting failure separately. Settings explains Back, optional matching and authorized file import. OCR, manual entry and validator rules are unchanged.
- How good it is — Good for recoverable settings errors. A failure to persist a preference cannot guarantee that subsequent sessions read a disabled preference.
- Tests and follow-up — Run the modelsettings JVM suite for failure, cancellation, retry and success. The remaining prevention gap is real first installation on supported hardware. Confirm offline and restricted download recovery, verified model activation and saved records independently before resubmitting.

## 2026-12-16 · Grounded offer review in Gallery

- Files changed — CouponFieldHarness, HybridCandidateAdapter, CropOcr, OfferCompletenessPolicy, CandidateCropExtractionService, CandidateCropVisualStateVerifier, the adapter and policy tests, and unfamiliar-coupon-review revision 10.
- Why and incident/failure — Thirteen offers required editing in prior development runs. A visible discount could be missing its conditions or include edge artifacts, badge counts or duplicate digits. Some unresolved prices never reached the selected reader.
- First loss — The hybrid adapter ended model routing after finding a merchant caption, while the crop service could accept a parser fragment without reconstructing the rest of its block.
- Root cause — Role selection, complete line coverage and independent price proof were treated as the same decision.
- What it solves and how it works — Route a witnessed block and other unresolved roles together. Check ordered crop references and preserve locked values. Use a bounded symbol and digit reread for a single suspected price. Prefer complete contiguous OCR rows near a caption or before a code. Require two independent focused readings before suggesting a changed repeated digit. Retain printed ellipses as hints only.
- Why the previous process missed it — Counting review rows and accepted offers missed partial text, wrong role boundaries and differences between raw and displayed price notation.
- Prevention added — Tests cover nested discounts, footer and code exclusion, caption separation, repeated digits, adjacent rows, incomplete labels, joint role routing and wrong digit rejection.
- How good it is — Bounded review recovery only. No model-generated value is accepted. Automatic-save policy, layout, schema and UI are unchanged.
- Tests/evidence — The four focused host suites passed 68 tests. Java 17 full host tests passed 1,693 with 7 skipped. Both debug assemblies, candidate invariants, spacing audit and whitespace checks passed on the development tree.
- Remaining risk and prevention gap — A missing symbol, poor image, mismatched reread, ambiguous line order or unsupported layout can still require editing. The same 23 development screenshots can measure regression on a phone. Fresh layout generalization requires separate data.

## 2026-12-16 · Ownership parity during Gallery verification

- Files changed — HybridCandidateAdapter, CandidateCropExtractionService analysis DTO, CandidateVerificationWorker, HybridCandidateAdapterTest and unfamiliar-coupon-review revision 9.
- Why and incident/failure — Three isolated crops reached review but lost existing code or expiry evidence during verification.
- First loss — The second ownership evaluation discarded the witnessed caption or reintroduced a non-price logo as a second offer.
- Root cause — The adapter and verifier constructed different ownership inputs from the same raw lines.
- What it solves and how it works — An ephemeral projection binds the retained partition, anchor, role references, code and date to immutable source readings. The verifier reconstructs the partition and reruns ownership only with matching evidence and the same review context. A caption is never a supported store. The original OCR stays intact.
- Why the previous process missed it — Counting opened review rows did not verify field-by-field continuity.
- Prevention added — Exercise both projections through the adapter and verification helper. Reject stale prefixes, different dimensions, substituted codes, invalid references and missing caption hints. Preserve original ownership evaluation when no projection applies.
- How good it is — Good for the bounded verification defect. No schema, model, UI or automatic-save changes.
- Tests/evidence — Java 17 focused adapter, worker and extraction tests, full host suite, both debug assemblies, pipeline invariants, spacing and whitespace.
- Remaining risk and prevention gap — Host tests cannot establish phone OCR quality or live persistence.
- Follow-up — Reconcile exact prefills and saved values separately in the focused six-image Moto run.

## 2026-12-16 · Initial Gallery review on unfamiliar layouts

- Files changed — CandidateLayoutProposalEngine, ReviewCouponSurfaceProposer, MeasuredReviewGridProposer, CandidateCropBoundaryValidator, HybridCandidateAdapter, ReviewIdentityEvidence, CandidateVerificationWorker, targeted tests and unfamiliar-coupon-review revision 8.
- Why and incident/failure — Of 24 complete coupons on 23 development screenshots, 12 failed before the user could review. The original Moto diagnostic used a separate database.
- First loss — Nine lacked measured IDs, two reached ownership with expiry alone and one had two apparent bundles.
- Root cause — Flat offer surfaces and grid captions lacked a dedicated closure and role check. OCR joined a rating to the merchant or confused a logo with a currency symbol. Repeated bundle generation then split ownership.
- What it solves and how it works — Anchor matching can exclude a letter-only currency-like logo beside an independently repeated merchant while retaining raw OCR. The trusted crop alone supplies rating-caption and award hints, even beside separated padded crops. The new layout route measures closed redemption and date panels or repeated captioned contours before one-shot model selection. Re-measure and require exact positive decisions. Do not change mutation, worker ownership or absence policy.
- Why the previous process missed it — Aggregate review counts hid missing records and the shared mixed-crop reason obscured the specific veto.
- Prevention added — Test clipped peers, touching or unknown footprints, ambiguous captions, crossing actions and missing dates. Compare the measured-ID count, selections, crop-local ownership, persisted records and replay identities separately.
- How good it is — Good for bounded development cases. In scratch Android diagnostics on nine prior misses, three field cases reached review and nine surfaces were measured before model selection. No saves or live model results are implied.
- Tests/evidence — Focused Robolectric checks, full Java 17 debug unit suite, both APK assemblies, pipeline invariants, spacing and whitespace checks. First incremental checks found stale adapter bytecode and a changed measured diagnostic count. Restore the diagnostic distinction and verify from a fresh compile.
- Remaining risk and prevention gap — Low-contrast, compressed or ambiguous layouts can still fail. Missing currency and uncertain characters require review. No fresh holdout proof.
- Follow-up — Run the original 23 through real Gallery and model checks, verify the owner's Vault after restart, and keep simulated answers separate. Never include user images or raw codes in logs committed to source control.

## 2026-07-01: Static Architecture Scanner Boundary

Files changed:

- `docs/agents/static-architecture-scanner.md`
- `docs/agents/README.md`
- `docs/agentic-build-agents.md`
- `scripts/check_agent_framework.py`
- `docs/knowledge-base/dynamic-memory.md`

Why:

- `codebase-memory-mcp` was useful for CouponTracker architecture scanning, but
  its normal install path can modify global Codex/MCP config and hooks.
- The repo needed an explicit rule that the tool is a static scanner only, not
  runtime truth for Android coupon uploads.

What it solves:

- Defines a safe local usage pattern:
  `CBM_CACHE_DIR=/private/tmp/cbm-cache` with the local binary at
  `/Users/C/Documents/codebase-memory-mcp-main/build/c/codebase-memory-mcp`.
- Blocks accidental `codebase-memory-mcp install`, auto-index, hooks, or
  `.codebase-memory/` artifacts during normal CouponTracker debugging.
- Requires scanner-backed modularity findings to be confirmed against source
  lines and the ideal extraction flow before being reported as architecture
  violations.
- Updates the agent-framework checker so the scanner boundary remains present.

How good it is:

Durable workflow guardrail. It keeps static graph scans useful for call tracing,
hotspot discovery, and modularity audits while preserving logcat, screenshot,
OCR, model output, database row, and UI state as the evidence of record for
runtime failures.

Remaining risk:

- The scanner output can still be noisy because the repo includes Android app
  code, docs, training scripts, generated assets, and C/C++ runtime files. The
  rules require focused `app/src/main/kotlin/...` queries to reduce this.

Tests/evidence:

```bash
python3 scripts/check_agent_framework.py
git diff --check
```

## 2026-07-01: AI Orch Modularity Pass For Verification And Single-Scan Routing

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropOcrReader.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/GemmaFieldLabelRunner.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionFieldLabelReader.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/OcrTargetedFallbackEvidence.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/SingleScanLayoutFallbackRouter.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/ExtractCouponUseCase.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/vision/OcrTargetedFallbackEvidenceTest.kt`
- `app/src/test/java/com/example/coupontracker/domain/usecase/ExtractCouponUseCaseSingleScanRouteTest.kt`
- `app/src/test/java/com/example/coupontracker/domain/usecase/CouponUseCaseBoundaryTest.kt`

Why:

- AI Orch reviewed a modularity report that identified active extraction and
  verification functions crossing architecture boundaries.
- The safest high-confidence fixes were to split field-label OCR/model stages,
  type the OCR-targeted fallback trust contract, and extract single-scan
  layout/full-image fallback routing from `ExtractCouponUseCase`.

What it solves:

- `VisionFieldLabelReader` now delegates crop OCR evidence to
  `VisionCropOcrReader` and Gemma timeout/model execution to
  `GemmaFieldLabelRunner`. The reader still owns the stage orchestration and
  JSON parsing, but no longer owns OCR IO and model timeout handling directly.
- `OcrTargetedFallbackEvidence` centralizes the fragile fallback trust contract
  that used to be repeated as source-string checks plus debug JSON parsing in
  `VisionEvidenceMergePolicy`.
- `SingleScanLayoutFallbackRouter` owns the layout probe, guarded full-image
  fallback probe, route events, and review fallback result for the single-scan
  no-crop path. `ExtractCouponUseCase` now keeps direct bitmap/scoped OCR
  extraction and crop-count route planning only.

How good it is:

- This is a behavior-preserving modularity slice. It reduces boundary crossing
  without rewriting the larger extraction services.
- It intentionally does not split `UniversalExtractionService`,
  `MultiCouponExtractionService`, or repository trust merge yet, because those
  are broader behavioral surfaces and need their own focused slices.

Remaining risk:

- `VerifyCouponWorker` still contains deterministic cleanup policy and should
  eventually delegate that to a dedicated deterministic verification cleaner.
- `VisionCropPreparer` still owns OCR fallback ambiguity/boundary policy; the
  next safe seam is extracting that into an `OcrTargetedFallbackBoundaryPolicy`.
- Repository field-trust merge remains a domain-policy extraction candidate.

Tests/evidence:

- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.vision.OcrTargetedFallbackEvidenceTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.domain.usecase.ExtractCouponUseCaseSingleScanRouteTest --tests com.example.coupontracker.domain.usecase.CouponUseCaseBoundaryTest`
- `git diff --check`

## 2026-07-01: OCR-First Ownership Scope And Verification Scheduler

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/CouponVerificationScheduler.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VerifyCouponWorker.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/SaveScannedCouponUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/CleanCouponUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/details/DetailViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/CouponFormViewModel.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractorTest.kt`
- `app/src/test/java/com/example/coupontracker/domain/usecase/CleanCouponUseCaseTest.kt`

Why:

- The previous ownership fix protected the verification worker path, but the
  primary OCR-first capture path still rejected multi-looking OCR before owned
  group extraction could run.
- WorkManager enqueue policy was still split across static
  `VerifyCouponWorker` helpers and direct callers, so Gemma backpressure,
  duplicate policy, constraints, and user-requested vs automatic semantics were
  not centralized.

What it solves:

- `OcrFirstCouponExtractor` now tries a proven owned OCR no-code group before
  broad multi-coupon rejection. When boxed OCR proves a foreground group such
  as `LENSKART / Free Home Eye / NO CODE NEEDED / Book Now`, capture can save
  that owned group instead of failing early as a mixed multi-coupon screenshot.
- Owned capture preserves the owned store, offer, no-code state, and layout
  state after final scoring/post-processing so CTA text such as `Book Now` does
  not get folded into the offer.
- Adds `CouponVerificationScheduler` as the single WorkManager scheduling
  boundary for Gemma verification. It applies global queueing, coupon-specific
  tags, battery/storage constraints, exponential backoff, automatic duplicate
  suppression, and user-requested replacement semantics.
- `CleanCouponUseCase` now enqueues explicit cleanup as user-requested
  verification instead of automatic `KEEP` behavior.
- `VerifyCouponWorker` no longer owns request construction; it remains focused
  on executing verification.

How good it is:

- This completes the remaining Lenskart failure path across both capture and
  verification worker routes for proven foreground no-code groups.
- It is still an incremental ownership contract: exact-code and expiry
  candidates should next be represented as group-owned candidates instead of
  only using the no-code group bridge.
- The scheduler gives global WorkManager backpressure without introducing a new
  queue table.

Remaining risk:

- Device replay is still required for live screenshot proof.
- The primary OCR-fast path uses the existing no-code ownership grouper as the
  first bridge. A full `CouponOwnershipResult -> owned candidates -> universal
  validation` flow remains the next broader architecture step for every field
  type.
- User-visible queued/running UI can now rely on tags/work state, but no new UI
  state reader was added in this slice.

Tests/evidence:

- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.capture.OcrFirstCouponExtractorTest --tests com.example.coupontracker.extraction.ownership.OwnedCouponFieldExtractorTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.domain.usecase.CleanCouponUseCaseTest --tests com.example.coupontracker.extraction.capture.OcrFirstCouponExtractorTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest`

## 2026-07-01: Owned OCR Field Labels And Runtime Layout Policy

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/OwnedCouponFieldExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionFieldLabelReader.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionRuntimePolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionVerificationConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/model/GemmaVisionCouponModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/layout/VlmCouponLayoutDetector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/layout/CouponLayoutDetectionPipeline.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/OwnedCouponFieldExtractorTest.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/layout/CouponLayoutDetectionPipelineTest.kt`

Why:

- AI Orch review found that the prior Lenskart/no-code recovery still left
  Gemma in charge of field labels after ownership proof. That meant a proven
  foreground OCR group could still be downgraded by placeholder Gemma output
  such as `store` / `offer` / `LOW_CONFIDENCE`.
- Runtime review found two scalable gaps: the reusable VLM layout detector did
  not use the same layout-specific Gemma profile as the worker path, and the
  layout detection pipeline still had a hardcoded 15 second timeout around a
  model stage whose configured response budget is 60 seconds.

What it solves:

- Adds `OwnedCouponFieldExtractor`, a reusable group-scoped OCR field extractor
  that turns a proven `CouponOwnershipGroup` into `VisionFieldExtraction`
  without asking Gemma for exact store, offer, code, or expiry text.
- `VisionCropPreparer` now carries the proven ownership group forward in
  `VisionInput`.
- `VisionFieldLabelReader` short-circuits Gemma field labeling when a trusted
  owned OCR group is available. This avoids the expensive placeholder-producing
  Gemma field-label pass for proven foreground no-code groups.
- Adds `VisionRuntimePolicy` and routes Gemma layout budgets through it.
- `VlmCouponLayoutDetector` now uses `GemmaVisionCouponModel.extractLayoutFromImage`
  for Gemma adapters, so the reusable VLM detector gets the same `layout` stage,
  image edge, and timeout budget as the worker path.
- `CouponLayoutDetectionPipeline` now gets detector timeout from
  `VisionRuntimePolicy` instead of a hardcoded 15 second constant.

How good it is:

- This fixes the measured Lenskart failure mode at the worker verification
  boundary: once ownership proof identifies `LENSKART / Free Home Eye /
  NO CODE NEEDED / Book Now`, final values can come from that owned OCR group
  even when Gemma field labels are low-confidence or placeholders.
- It reduces runtime pressure for proven ownership groups by skipping the
  130-second Gemma field-label budget.
- It is still not the whole capture architecture. The remaining scalable work is
  to route the primary OCR-first capture path through `CouponOwnershipResult`
  before `UniversalExtractionService`, so all store/code/expiry/description
  candidates carry group ownership.

Remaining risk:

- Device replay is still required to prove the live screenshot now saves
  `LENSKART / Free Home Eye / NO_CODE_NEEDED`.
- The exact-code and expiry paths need the same owned-candidate contract before
  full multi-card capture can be called finished.
- Scheduler/backpressure is improved by avoiding one Gemma call in the proven
  ownership case, but a full `CouponVerificationScheduler` is still needed to
  expose queued/running state and cap global Gemma work.

Tests/evidence:

- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.ownership.OwnedCouponFieldExtractorTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.ownership.OwnedCouponFieldExtractorTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.layout.CouponLayoutDetectionPipelineTest`

## 2026-07-01: Coupon Ownership Layer And Lenskart No-Code Recovery

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipModels.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipGrouper.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipResolver.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipGrouperTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipResolverTest.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`
- `docs/knowledge-base/roadmap.md`
- `docs/knowledge-base/dynamic-memory.md`

Why:

- Phone evidence showed the foreground modal was `LENSKART / Free Home Eye /
  NO CODE NEEDED / Book Now`, while dimmed background cards included BE 10X and
  MakeMyTrip.
- Gemma layout returned low-confidence or unusable bounds. The OCR-targeted
  fallback crop was then broad enough to mix foreground and background text, so
  merge correctly rejected it as ambiguous/unproven and saved `Unknown Store /
  Needs review`.
- The prior safety fix kept unproven OCR fallback crops review-only, but the
  no-code modal proof path was still too brittle: it could be skipped when the
  baseline coupon carried a polluted background code, and merge still required
  Gemma to label `NO_CODE_NEEDED` even when proven crop OCR had the literal
  no-code text.
- AI Orch review found that solving only the modal pattern would be too patchy.
  The scalable fix must make coupon ownership explicit: group visible OCR spans
  before field extraction, then let validators decide whether those grouped
  fields can become trusted truth.

What it solves:

- Introduces `extraction/ownership` as the reusable layer for coupon grouping:
  `CouponOwnershipGroup`, `OwnedOcrSpan`, `CouponOwnershipResult`, group type,
  ownership signal, score, confidence, ambiguity, and diagnostics.
- Adds `CouponOwnershipResolver`, which turns layout card regions plus boxed OCR
  spans into coupon-owned groups. This is the general path for
  `layout cards -> owned OCR spans -> field extraction -> validation`.
- Adds `CouponOwnershipGrouper`, which can positively prove a no-code coupon
  group from a `store -> offer -> NO CODE NEEDED -> action` boxed-text cluster
  even when the saved baseline has a background code.
- Exact-code modal proof still has priority when the saved code is present and
  its own foreground code/action cluster is proven.
- Proven OCR fallback crops with visible `NO CODE NEEDED` can set
  `codeState=NO_CODE_NEEDED` even if Gemma's field-label pass reports
  `codeState=UNKNOWN`.
- Ambiguous or unproven `ocr_targeted_fallback` crops remain review-only.

How it works:

- `VisionCropPreparer` delegates no-code fallback ownership proof to
  `CouponOwnershipGrouper` instead of owning that pattern internally.
- The fallback records `boundaryProofSource=ocr_no_code_ownership_group` only
  when the ownership group is not ambiguous and has enough confidence.
- `CouponOwnershipResolver` assigns boxed OCR spans to detected layout groups
  by geometry and returns review diagnostics when no trusted group exists.
- Fallback ordering is explicit: a proven exact-code cluster wins when an exact
  saved code is anchored; otherwise a proven no-code modal cluster can win
  before a loose store/description crop. If neither proof exists, the old
  ambiguity/review behavior applies.
- `VisionEvidenceMergePolicy` treats proven OCR fallback no-code evidence as
  field-state evidence, not model truth. Store/description still need OCR
  support, and the fallback still needs `singleCardBoundaryProven=true`.

How good it is:

- This is a real scalable slice, not just a merchant or modal patch: ownership
  now has named models, resolver tests, grouping tests, and worker integration.
- It is still an incremental slice. Field extraction is not fully rewritten to
  consume `CouponOwnershipResult` everywhere yet, but the fallback worker no
  longer invents no-code ownership inside a private method.
- It keeps the Zepto safety rule intact: absence of ambiguity is still not
  enough; there must be positive single-card/group boundary proof.

Remaining risk:

- This is still boxed-OCR geometry, so connected-device replay is needed for the
  exact saved screenshot after installing the build.
- If OCR misses boxes for one of store, offer, no-code, or action, the fallback
  intentionally remains review-only.
- The next scalable step is to run ordinary store/code/expiry extraction against
  `CouponOwnershipResult` groups, not full screenshot OCR or worker-local crops.

Tests/evidence:

- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.ownership.CouponOwnershipGrouperTest --tests com.example.coupontracker.extraction.ownership.CouponOwnershipResolverTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug`
- `git diff --check`
- `/Users/C/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-universal-debug-v1.1.29.apk`
- `/Users/C/Library/Android/sdk/platform-tools/adb shell dumpsys package com.example.coupontracker` showed `versionName=1.1.29` and `lastUpdateTime=2026-07-01 13:57:26`.

## 2026-06-28: Operational Agent Framework Gates

Files changed:

- `docs/agentic-build-agents.md`
- `docs/agents/README.md`
- `docs/agents/orchestration-workflow.md`
- `docs/agents/templates/evidence-packet.md`
- `docs/agents/templates/shortcut-audit.md`
- `docs/agents/templates/kb-update-decision.md`
- `scripts/check_agent_framework.py`

Why:

- The agent roster described roles, but future coding agents still needed
  executable gates for evidence, shortcut prevention, proof reporting, and KB
  update decisions.
- Follow-up audit found the gates still did not force agents to prove the first
  failing stage and direct root cause before implementation.

What it solves:

- Adds a repo-side orchestration workflow that requires pre-change evidence,
  ideal-flow comparison, a first-loss/root-cause gate, a shortcut audit,
  validation results, and a structured handoff before agent work is accepted.
- Adds templates for evidence packets, shortcut audits, and knowledge-base
  update decisions.
- Blocks downstream extraction, VLM, OCR, merge, validation, UI, or worker
  patches until the agent records the first failing stage, direct root cause,
  evidence for that cause, rejected alternate causes, and why the fix belongs
  at that layer.

How it works:

- `docs/agentic-build-agents.md` now points agents to the operational workflow.
- `docs/agents/orchestration-workflow.md` now contains a hard first-loss
  root-cause gate before shortcut review and implementation.
- `docs/agents/templates/evidence-packet.md` now requires first failing stage,
  direct root cause, evidence, rejected alternates, and layer ownership fields.
- `scripts/check_agent_framework.py` verifies the required agent framework
  files and gate language are present, including first-loss/root-cause terms.

How good it is:

- Good documentation/process gate. It is intentionally lightweight and does not
  touch Android runtime code. The new gate is stronger because it makes symptom
  patches review-blocked unless the first loss is proven.

Remaining risk:

- The framework is a static check and instruction set, not a CI-enforced
  Android-code diff gate.
- Static checks prove the required language exists, not that every future agent
  will reason correctly.

Tests/evidence:

- `python3 scripts/check_agent_framework.py`
- `git diff --check`

## 2026-06-28: Multi-Agent Architecture Completion Pass

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/ExtractCouponUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/BatchImageExtractionOrchestrator.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/TextExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/TextCouponInfoExtractor.kt`
- `app/build.gradle.kts`
- `app/src/androidTest/java/com/example/coupontracker/HiltTestRunner.kt`
- `scripts/run_android_extraction_smoke.sh`
- `scripts/prove_real_screenshot_regressions.py`
- `scripts/prove_github_actions_runtime.sh`
- `.github/workflows/ci.yml`
- Focused unit tests for single-scan routing, batch image extraction, text coupon
  info extraction, and screenshot proof automation.

Why:

- The remaining agent-roster items were to move scanner execution out of
  ViewModels, make `ExtractCouponUseCase` own real single-scan routing, thin
  batch orchestration, split the remaining `TextExtractor` facade, and add
  recurring proof for screenshot and workflow checks.
- Prior device proof also had a test-infra blocker: Hilt android tests were
  launched with the production application.

What it solves:

- `ExtractCouponUseCase.routeSingleScan(...)` now owns crop detection routing,
  layout probe routing, guarded full-image fallback choice, and OCR fallback
  extraction outcome selection.
- `ScannerViewModel` now handles UI/save/preview presentation for route
  outcomes instead of executing the route itself.
- `BatchImageExtractionOrchestrator` owns image-level batch crop isolation,
  crop extraction, pipeline selection, OCR-first crop fallback, URI persistence,
  and batch strategy telemetry.
- `BatchScannerViewModel` now delegates image extraction to the orchestrator.
- `TextCouponInfoExtractor` owns full coupon-info assembly while
  `TextExtractor` stays as the public compatibility facade.
- Connected Hilt android tests now use `HiltTestRunner`.
- Screenshot proof automation now verifies committed golden replay fixtures and
  inventories the real screenshot corpus without pretending inventory-only
  screenshots are field-level goldens.
- GitHub Actions proof has a scriptable check path, and CI can run the replay
  fixture proof.

How it works:

- The ViewModels pass runtime callbacks for detector/OCR/UI-owned resources to
  domain/capture orchestrators, keeping bitmap ownership and UI state local.
- The new extraction/use-case tests exercise route outcomes and crop-first
  batch behavior directly.
- The connected smoke script treats the Gradle connected test result as the
  pass/fail signal and makes report pulling best-effort because AGP cleanup can
  remove the target package before `adb pull`.

How good it is:

- Good architectural progress. `ScannerViewModel` is now about 1,252 LOC,
  `BatchScannerViewModel` about 524 LOC, and `TextExtractor` about 240 LOC.
  The code is more modular without changing crop-first/OCR-first semantics.

Remaining risk:

- `ScannerViewModel` still owns UI/save/preview handling after route outcomes.
- Real manual app-flow proof is still needed for re-uploading/verifying
  BigBasket, MakeMyTrip, Lenskart/no-code, Leaf-style modal, and multi-card
  screenshots, then pulling DB/logcat.
- GitHub Actions runtime proof is blocked locally until `gh auth` is refreshed.
- The connected smoke report file may not be pullable after AGP package cleanup,
  although the on-device test itself passes.

Tests/evidence:

- `git diff --check`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:compileDebugKotlin`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests 'com.example.coupontracker.domain.usecase.*' --tests 'com.example.coupontracker.extraction.capture.*' --tests 'com.example.coupontracker.extraction.rules.TextCouponInfoExtractorTest' --tests 'com.example.coupontracker.util.TextExtractorTest'`
- `python3 scripts/prove_real_screenshot_regressions.py`
- `bash -n scripts/prove_github_actions_runtime.sh`
- `PYTHONPYCACHEPREFIX=/tmp/coupontracker-pycache python3 -m py_compile scripts/prove_real_screenshot_regressions.py tests/proof/test_screenshot_regression_proof.py`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug`
- `PATH="/Users/C/Library/Android/sdk/platform-tools:$PATH" JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./scripts/run_android_extraction_smoke.sh`
- `scripts/prove_github_actions_runtime.sh` reported invalid `gh` auth for
  account `chetank2`.

## 2026-06-28: Branch Cleanup Workflow Review Fix

Files changed:

- `.github/workflows/delete-merged-branches.yml`
- `docs/knowledge-base/dynamic-memory.md`

Why:

- Review found the branch-cleanup workflow still had active correctness risks,
  not just architectural follow-up work.

What it solves:

- Prevents the pull-request closed path from trying to delete protected branches
  such as `main`, `feature/qwen-multi-coupon-extraction`, or `gh-pages`.
- Prevents bash `set -e` from aborting scheduled cleanup on the first
  successful or failed counter increment.

How it works:

- Adds an explicit protected-branch `case` guard before PR-triggered deletion.
- Replaces post-increment arithmetic with pre-increment arithmetic for cleanup
  counters.

How good it is:

- Narrow workflow-only fix. It does not affect Android extraction behavior.

Remaining risk:

- Workflow behavior still needs GitHub Actions runtime proof on the next PR
  close or scheduled/manual run.

Tests/evidence:

- `git diff --check`
- `bash -n` on the extracted workflow shell blocks.

## 2026-06-28: Debug Build Installed After Description Extractor Refactor

Files changed:

- `docs/knowledge-base/dynamic-memory.md`

Why:

- After the description-extractor refactor and required Gradle checks passed,
  the connected phone needed proof that the verified build was actually
  installed.

What it solves:

- Records the device-side install evidence for the same branch that contains
  `refactor extraction agent architecture` and
  `refactor coupon description extraction`.

How it works:

- Installed `app/build/outputs/apk/debug/app-universal-debug-v1.1.29.apk` using
  `adb install -r`.
- Verified package metadata with `adb shell dumpsys package
  com.example.coupontracker`.

How good it is:

- Good install proof. It confirms the phone has the latest debug package, but it
  is not a coupon-regression proof because no fresh screenshot upload/DB/logcat
  verification was run after install.

Remaining risk:

- Still need user/device interaction to re-upload or re-verify the target
  coupon cases, then pull DB/logcat and confirm no background OCR corruption.

Tests/evidence:

- `/Users/C/Library/Android/sdk/platform-tools/adb devices` returned
  `ZD2226NNY9	device`.
- `/Users/C/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-universal-debug-v1.1.29.apk`
  returned `Success`.
- Package metadata: `versionCode=10129`, `versionName=1.1.29`,
  `lastUpdateTime=2026-06-28 18:57:19`.

## 2026-06-28: Coupon Description Rules Extracted From TextExtractor

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponDescriptionExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/TextExtractor.kt`
- `app/src/test/java/com/example/coupontracker/extraction/rules/CouponDescriptionExtractorTest.kt`

Why:

- `TextExtractor` owned store, code, expiry, metadata, and a large coupon
  description rule cluster, making the next modularity slices harder to review.
- Description extraction has its own sensitive behavior around offer wording,
  OCR cleanup, code/action stripping, and rupee artifact repair, so it needs a
  dedicated rules owner.

What it solves:

- Moves deterministic coupon-description parsing into
  `CouponDescriptionExtractor` while keeping `TextExtractor.extractDescription`
  and `extractCouponInfoSync` as compatibility call sites.
- Keeps crop-first/OCR-first semantics unchanged because no capture routing,
  model cleanup, merge policy, or validation ownership changed.

How it works:

- `TextExtractor` now delegates description extraction and raw offer fallback to
  `CouponDescriptionExtractor`.
- The new extractor contains the existing pattern priority, protected
  code/expiry/action filtering, offer continuation rules, monetary summaries,
  and rupee OCR artifact repairs.

How good it is:

- Narrow refactor. Behavior should be preserved because the moved rules are
  wired behind the same public `TextExtractor` methods and backed by both the
  existing `TextExtractorTest` surface and direct description-extractor tests.

Remaining risk:

- Low. The new class constructs its own `StoreNameExtractor` for one monetary
  summary fallback, matching the previous behavior path through
  `TextExtractor.extractStoreName`.

Tests/evidence:

- `git diff --check`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.rules.CouponDescriptionExtractorTest --tests com.example.coupontracker.util.TextExtractorTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug`

## 2026-06-28: VerifyCouponWorker Thin-Slice Use Case Extraction

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/worker/VerifyCouponWorker.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/VerifyCouponUseCase.kt`
- `app/src/test/java/com/example/coupontracker/domain/usecase/VerifyCouponUseCaseTest.kt`

Why:

- `VerifyCouponWorker` mixed WorkManager orchestration with pure cleanup-state
  decisions, making future worker thinning risky.
- The first safe slice was to extract state transitions and verification gating
  without touching crop-first extraction, model prompts, merge policy, Room, or
  WorkManager enqueue behavior.

What it solves:

- The worker no longer owns the pure decisions for starting cleanup, holding a
  deterministic baseline in `RUNNING` while vision runs, deciding whether
  automatic vision verification should run, or merging latest cleanup state.

How it works:

- `VerifyCouponWorker` delegates pure cleanup-state decisions to
  `VerifyCouponUseCase`.
- The use case is Android-free and testable with a fixed clock, while the worker
  still owns repository IO, bitmap lifecycle, WorkManager result handling, and
  model/crop orchestration.

How good it is:

- Narrow architecture refactor. Behavior should be unchanged because the moved
  code is copied behind the same call sites and covered by focused tests.

Remaining risk:

- Low. The worker still owns most IO, bitmap/model work, deterministic cleanup,
  and persistence orchestration, so this is only the first thinning slice.

Tests/evidence:

- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.domain.usecase.VerifyCouponUseCaseTest`
- `JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest`
- `git diff --check`

Follow-up:

- Continue moving deterministic cleanup construction, crop/model orchestration,
  and vision failure persistence into focused use cases or policies.

## 2026-06-28: Knowledge Base Update Gate For Code Changes

Files changed:

- `AGENTS.md`
- `docs/agentic-build-agents.md`
- `docs/knowledge-base/knowledge-base-contract.md`
- `docs/knowledge-base/dynamic-memory.md`

Why:

- Agents were able to diagnose and patch code, but the reasoning behind changes
  could remain only in chat or in a one-off audit.
- When the reason for a change is not captured in the repo, later agents must
  reconstruct it from diffs and can confuse current behavior with older audits.

What it solves:

- Every non-trivial code change now has an explicit knowledge-base update
  checkpoint.
- The update must explain why the change was made, what it solves, how it works,
  how good the fix is, remaining risk, tests/evidence, and follow-up.

How it works:

- Root `AGENTS.md` now requires a knowledge-base update decision whenever code
  changes.
- `docs/knowledge-base/knowledge-base-contract.md` defines the code-change entry
  format and quality scale.
- `docs/agentic-build-agents.md` makes the Knowledge Base Agent the automatic
  documentation gate after code-changing work and adds a handoff field for the
  KB decision.

How good it is:

- Good process fix. It makes future agent behavior explicit and reviewable.
- It is not a runtime automation or CI hook yet; it depends on agents following
  the repo instructions.

Remaining risk:

- A future agent can still forget the rule unless a CI/check script or commit
  hook validates KB updates against code diffs.

Tests/evidence:

- Documentation-only change. Verified with `git diff --check`.

Follow-up:

- Add a lightweight script or CI check that warns when `app/src/main` changes
  without a matching knowledge-base update or an explicit no-update rationale.

## 2026-06-27: State-Aware Vision Pipeline Follow-Ups

Context:

- Repo: `/Users/C/Documents/coupontracker-qwen`
- Branch: `feature/qwen-multi-coupon-extraction`
- Main commit: `13b674071` (`Implement state-aware vision verification pipeline`)
- Related commits:
  - `2c326061a` (`fix(worker): keep Gemma verification from persisting partial OCR cleanup`)
  - `4f779afba` (`fix(extraction): save multi-coupon previews`)

### What Changed

`13b674071` made state-aware VLM verification current architecture:

- Room DB moved to schema 16.
- `Coupon` gained `codeState`, `expiryState`, `layoutState`, and
  `debugVisionEvidence`.
- New `extraction/vision` classes parse VLM cards, field states, layout states,
  bounds, evidence, and VLM/OCR merge decisions.
- Confidence scoring and UI learned no-code/no-visible-expiry states.

`2c326061a` fixed a worker bug:

- deterministic OCR cleanup is a baseline when Gemma will run,
- it should not be persisted as final trusted cleanup before vision completes,
- user edits are preserved through the latest-state merge.

`4f779afba` fixed a multi-coupon data-loss issue:

- layout-detected preview must keep all detected coupons,
- not only the highest-confidence coupon.

### Why It Was Needed

Device/logcat checks showed the same root class repeatedly:

- full-screen OCR mixed foreground modal text with background cards,
- background no-code text overrode active-card codes,
- previous-card expiry beat current-card expiry,
- weak fragments such as `off` or `Saved offer` became descriptions,
- Gemma parse failures surfaced raw JSON errors,
- verification UI looked finished while WorkManager was still running or was
  replaced by duplicate taps.

The product-level correction was:

```text
VLM for visual structure and field labels.
OCR for exact text.
Validator/scorer for trust.
UI for explicit review state.
```

### Two-Pass Gemma Verification

Current follow-up work moves verification toward:

```text
full screenshot -> Gemma layout JSON only
active card/modal crop with padding
crop OCR for exact visible text
Gemma crop field-label JSON
merge OCR-supported values + VLM states
review on low confidence or contradiction
```

Implementation points:

- `VerifyCouponWorker.prepareTwoPassVisionInput(...)` runs full-screen layout
  detection first and falls back to OCR-targeted crop.
- Layout JSON uses normalized bounds and rejects final coupon fields.
- Crop details, parse failures, normalized bounds, and raw vision JSON are
  stored in `debugVisionEvidence`.
- Crop OCR is used as the support text for final field-label merging.

P1 rule:

- Cropped vision verification must never use full-screen OCR as proof for a
  code, expiry, store, or offer field.
- Full-screen OCR may help select or debug a crop, but it cannot validate final
  cropped field evidence.
- If crop OCR is blank or unusable for a field, route the coupon to review
  instead of proving it from full-screen OCR.

### Vision Parser Lessons

Recent parser hardening:

- support layout-only JSON with normalized bounds,
- support field-label JSON under `fields`,
- allow confidence `0.0` so low-confidence outputs can route to review instead
  of failing parse,
- clamp minor normalized-bound drift,
- reject final coupon fields in layout-only responses,
- convert raw parser failures into safe UI messages.

### Merge Lessons

`mergeVisionFieldLabels(...)` is now code-first:

- OCR-supported current code or VLM-labeled code wins.
- `NO_CODE_NEEDED` is accepted only if no supported code exists.
- Unsupported preserved codes force review.
- VLM-labeled expiry can replace stale OCR expiry when supported by crop OCR.
- A coupon cannot be cleaned with `expiryState=PRESENT` and `expiryDate=null`.

`VisionOcrMergePolicy` now uses labeled evidence for store, description, code,
and expiry; it keeps legal boilerplate out of descriptions and marks low
confidence/unknown state for review.

### MakeMyTrip Device Failure

Observed screenshot:

- File on phone: `coupon_20260626_181426_916.jpg`
- Foreground modal:
  - store: `MAKEMYTRIP FLIGHTS`
  - offer: `Flat 15% off*`
  - code: `FLYMART`
- Background cards contained `NO CODE NEEDED`.

DB before fix:

- `redeemCode=null`
- `codeState=NO_CODE_NEEDED`
- `layoutState=LOW_CONFIDENCE`
- cleanup failed after a Gemma parse issue

Root cause:

- `CouponCodeExtractor` had a global no-code veto.
- Once removed, generic whole-screen code fallback could still pick a
  background code before the active modal code.

Fix:

- no-code text is no longer a global code-extraction veto,
- standalone alpha codes such as `FLYMART` are accepted only with offer/action
  context,
- selected-offer/store-scoped code lookup runs before generic whole-screen code
  fallback,
- hyphenated selected-card codes preserve hyphens.

Regression tests:

- `CouponCodeExtractorTest.extracts foreground modal code even when background card says no code needed`
- `TextExtractorRobolectricTest.extractCouponInfo_keepsMakeMyTripModalCodeWhenBackgroundCardsSayNoCodeNeeded`

### BigBasket And Expiry Lessons

BigBasket-style wallet screens showed that previous-card expiry can survive
verification if crop-labeled expiry is ignored.

Fix direction:

- parse crop-labeled expiry even when current OCR already has an expiry,
- replace stale full-screen expiry when crop OCR supports the VLM-labeled expiry,
- review if `PRESENT` does not produce an actual saved date.

### IDFC No-Code Lessons

IDFC-style no-code modals are valid coupons:

- store can be `IDFC FIRST Bank`,
- description can be `Monthly Interest`,
- `redeemCode=null`,
- `codeState=NO_CODE_NEEDED`,
- `expiryState=NOT_VISIBLE`.

Do not fail only because code or expiry is absent when field states explain the
absence.

### Apple/AGEasy Description Lessons

Legal/support boilerplate must not become the saved offer.

Keep:

- main redeemable offer in `description`,
- terms/legal/support text in `rawOcrText`, debug evidence, or future terms
  storage.

### Rupee OCR Artifact Lessons

Rupee glyphs are often misread as `7` or `z`, but broad fixes are dangerous.

Rejected pattern:

```text
every 7xxx* amount -> ₹xxx*
```

Reason:

- legitimate prices such as `7999*` can be real.

Current direction:

- repair only when raw OCR has supporting split-line evidence,
- keep tests for legitimate high-value prices.

### Verification UI Lessons

Current product guidance:

- disable Verify while cleanup is pending/running,
- use `ExistingWorkPolicy.KEEP` to avoid duplicate Verify taps replacing a job,
- show Gemma-running state clearly,
- avoid raw JSON/parser error text in UI,
- long term: expose which field needs review.

Risk:

- `KEEP` can block retries if a job gets stuck pending/running, so state reset
  and retry UX need attention.

### Testing Evidence

After the MakeMyTrip fix, these checks passed:

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

Installed debug APK on device `ZD2226NNY9`:

```text
versionCode=10129
versionName=1.1.29
lastUpdateTime=2026-06-26 18:29:34
```

### Open Follow-Ups

- Add worker tests for layout success, layout fallback, field-label parse
  failure, `KEEP` retry behavior, and no-code/no-expiry persistence.
- Add a P1 regression/device check proving cropped vision verification routes
  to review when crop OCR is blank instead of using full-screen OCR as proof.
- Consider consolidating duplicated merge logic between `VerifyCouponWorker`
  and reusable vision merge policies.
- Improve review UI to identify the uncertain field/stage.
- Keep adding screenshot corpus cases from real device failures.

## 2026-06-28: Production Shortcut Removal And Routing Seams

### What Changed

- Removed the user-visible API diagnostics placeholder route and its dead
  `ApiTester`.
- Removed the model checksum bypass sentinel from model config/downloaders.
- Removed production Room destructive migration fallback.
- Removed the reachable native-LLM-unavailable stub that returned fake coupon
  data such as `Mock Store` and `MOCK50`.
- Added `SingleScanRoutingUseCase` as the first pure domain seam for scanner
  crop-count routing decisions.
- Updated extraction docs to reflect current crop-first scanner routing instead
  of old strategy-switched routes.

### Why

- User coupon data must not be wiped by a missing migration.
- Model failures must fail closed or route to review; they must never synthesize
  production-looking coupon fields.
- Scanner routing needs to move out of `ScannerViewModel` incrementally without
  changing crop-first behavior.
- Docs should describe active routes so future agents do not patch stale paths.

### How It Works

- Room now uses only explicit migrations registered in `CouponDatabase`.
- Model download config uses `null` for unknown upstream checksums; any supplied
  checksum must be a real SHA-256.
- `LlmRuntimeManager.createMLCEngine()` returns `null` when native runtime is
  unavailable instead of creating a mock inference engine.
- `ScannerViewModel.routeDetectedCouponCrops(...)` delegates crop-count route
  choice to `SingleScanRoutingUseCase`, while the ViewModel still performs UI
  state updates and persistence side effects.

### Verification

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

Focused tests added:

- `CouponUseCaseBoundaryTest`
- `RealModelConfigTest`
- `SingleScanRoutingUseCaseTest`

### Remaining Risk

- `ScannerViewModel` still owns most scan orchestration and side effects.
- `BatchScannerViewModel` still owns batch orchestration.
- Screenshot regression corpus is still too small for the real coupon failures
  seen on device.
- Legacy XML fragments/navigation remain until a dedicated migration removes
  Safe Args references.

### Follow-Up

- Move layout routing and guarded fallback execution behind scanner use cases.
- Move batch routing into a batch use case/router.
- Expand real screenshot regression fixtures for BigBasket, MakeMyTrip,
  Lenskart no-code, crop OCR blank, and malformed Gemma JSON.

## 2026-06-28: Scanner And Batch Refactor Slice

### What Changed

- Added `SingleScanRoutingUseCase` for crop-count scanner route decisions.
- Added `BatchCaptureItemProcessor` for per-item batch routing.
- Added regression harness cases for MakeMyTrip, BigBasket, Lenskart no-code,
  and full-image evidence rejection.

### Why

- `ScannerViewModel` and `BatchScannerViewModel` are still too large, but route
  moves must be behavior-preserving.
- The safest first move is pure decision/routing code with focused tests while
  leaving UI state and persistence side effects in the existing ViewModels.
- Real screenshot failures need executable regression coverage before deeper
  extractor refactors.

### How It Works

- `SingleScanRoutingUseCase` maps detector availability and crop count to:
  layout-then-guarded-fallback, single-crop processing, or multi-coupon
  selection.
- `BatchCaptureItemProcessor` maps one selected batch item to PDF processing,
  unsupported-file failure, bitmap decode failure, or image coupon extraction
  while making bitmap release explicit.
- Regression harness tests exercise merge and crop-evidence contracts without
  requiring device Gemma runtime.

### Verification

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
```

Focused tests:

- `SingleScanRoutingUseCaseTest`
- `BatchCaptureItemProcessorTest`
- `ScreenshotExtractionRegressionHarnessTest`

### Remaining Risk

- ViewModels still own side-effect execution and UI state transitions.
- Layout route execution and guarded fallback execution are not yet extracted.
- Batch save/review orchestration is still in `BatchScannerViewModel`.

### Follow-Up

- Move scanner layout execution into a use case after adding route-state tests.
- Move batch save/review orchestration into a use case.
- Continue splitting field extraction only with screenshot fixture coverage.

## 2026-06-28: Full-Image Fallback Probe Extraction

### What Changed

- Added `FullImageFallbackProbe` under `extraction/capture`.
- `ScannerViewModel` no longer normalizes fallback OCR text or performs fallback
  screenshot classification directly.
- Existing fallback decision policy remains unchanged.

### Why

- Full-image fallback is a sensitive path because it can reintroduce background
  card contamination if it grows unchecked.
- Moving OCR-result normalization and classification into extraction/capture
  makes the behavior testable while preserving the ViewModel's UI/persistence
  responsibilities.

### How It Works

- The probe runs the provided OCR function, converts OCR success/error into
  `rawOcrText`, classifies non-blank text, and returns a
  `FullImageFallbackDecision`.
- The ViewModel logs the route and either runs guarded full-image OCR or saves a
  review coupon exactly as before.

### Verification

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.ui.viewmodel.ScannerViewModelFullImageFallbackTest
```

### Remaining Risk

- The guarded full-image path still exists for likely single screenshots.
- The next deeper slice is moving the final fallback execution/save behavior
  behind a use case or route executor.

### Follow-Up

- Extract layout-route execution from `ScannerViewModel`.
- Extract fallback save/review execution from `ScannerViewModel`.

## 2026-06-28: Fallback Review Factory And Batch Save Use Case

### What Changed

- Added `FullImageFallbackReviewCouponFactory`.
- Added `SaveBatchCouponsUseCase`.
- `ScannerViewModel` no longer owns fallback review coupon field/evidence
  construction.
- `BatchScannerViewModel` no longer owns the repository insert loop for saving
  processed batch coupons.

### Why

- Fallback review coupon metadata must remain consistent and tested because it
  protects against unsafe full-image extraction.
- Batch save behavior belongs at a use-case boundary, not inside UI state code.

### How It Works

- `FullImageFallbackReviewCouponFactory` builds the low-confidence review coupon
  with fallback guard evidence, raw OCR, image URI, and capture timestamp.
- `SaveBatchCouponsUseCase` inserts processed coupons in order through
  `CouponRepository`.
- ViewModels still own UI state, errors, and reset behavior.

### Verification

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.domain.usecase.SaveBatchCouponsUseCaseTest --tests com.example.coupontracker.extraction.capture.FullImageFallbackReviewCouponFactoryTest
```

### Remaining Risk

- Fallback review persistence and preview routing are still in
  `ScannerViewModel`.
- Batch save success/error UI handling is still in `BatchScannerViewModel`.

### Follow-Up

- Extract fallback review persistence/preview routing.
- Extract batch save result state mapping.

## 2026-06-28: Agent-Orchestrated Routing And Native Fallback Hardening

### Date

2026-06-28

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/SingleScanRoutingUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/BatchScanReadinessUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponBlockSelector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/TextExtractor.kt`
- `app/src/main/cpp/mlc_llm_jni.cpp`
- `app/src/main/cpp/native_bridge/MlcLlmNativeBridge.cpp`
- Focused tests for the above use cases, rule selector, and JNI fallback contract.

### Why

- Scanner and batch ViewModels were still making route/action decisions that
  belong in domain/extraction boundaries.
- Native inference failure still had coupon-shaped fallback behavior in the C++
  layer, which could be mistaken for extracted coupon data.
- `TextExtractor` still concentrated multi-card block selection with the rest
  of field extraction rules.

### What It Solves

- Single-scan crop-count routing now has a testable domain action plan instead
  of hardcoded telemetry strings in the ViewModel.
- Batch scan startup readiness now has a testable use-case boundary for ready,
  OCR-anchor fallback, and abort decisions.
- Native text/vision inference failure returns null so Kotlin failure handling
  can fail closed instead of parsing synthetic coupon-shaped JSON.
- Wallet/card block selection now lives in `CouponBlockSelector`, preserving
  the public `TextExtractor.extractCouponBlockForStore(...)` adapter.

### How It Works

- `SingleScanRoutingUseCase.planAfterCropDetection(...)` returns the route
  action, reason, and executed strategy name used by `ScannerViewModel`.
- `BatchScanReadinessUseCase.decide(...)` returns UI-safe readiness messages
  and telemetry reasons before batch processing starts.
- JNI text/vision paths return `nullptr` on engine failure or invalid handles.
- `CouponBlockSelector.selectForStore(...)` owns the selected-card block
  boundary scan and delegates shared line predicates to `CouponTextBlocks`.

### How Good It Is

Good. The changes reduce hardcoded route/mock/fallback behavior and add focused
tests, but ViewModels still own execution side effects and `TextExtractor` still
contains store, description, expiry, and metadata extraction.

### Remaining Risk

- `ScannerViewModel` still executes layout routing, fallback persistence, and
  preview/UI state transitions.
- `BatchScannerViewModel` still owns most detection/extraction orchestration
  after readiness.
- `TextExtractor` remains large; next safe splits are store-name, description,
  expiry, and metadata extractors.
- Device screenshot regression proof is still needed after deeper route moves.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.rules.CouponBlockSelectorTest --tests com.example.coupontracker.util.TextExtractorTest --tests com.example.coupontracker.domain.usecase.SingleScanRoutingUseCaseTest --tests com.example.coupontracker.domain.usecase.BatchScanReadinessUseCaseTest --tests com.example.coupontracker.llm.JniFallbackContractTest
```

Subagents also reported passing:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

## 2026-07-01 - Vision Review-Only Preservation Fix

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

Review found two regressions in the new trust/verification flow:

- unsafe OCR-targeted fallback review could overwrite saved store/description
  with generic review values before persisting the failed verification result,
- a carried-forward expiry date could be treated as newly verified evidence and
  upgraded from an OCR guess.

### What It Solves

- Ambiguous or unproven OCR-targeted fallback now preserves the current saved
  store and description while still marking the merge as review-required.
- Expiry trust is upgraded only when a new vision/crop expiry value is parsed;
  preserving the current expiry no longer counts as verification.
- Regression tests cover both behaviors.

### How Good It Is

Narrow behavior fix. It keeps the scalable trust model intact while correcting
the review-only write boundary: failed verification may flag a coupon, but it
must not erase useful saved fields.

### Remaining Risk

- Unsafe fallback can still update some state fields such as no-code state when
  policy allows it. Store/description preservation is fixed because those were
  the user-visible values at risk of destructive overwrite in this review.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
```

## 2026-07-01 - OCR Shortcut And Legacy Trust Restore Fix

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractor.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractorTest.kt`
- `app/src/main/kotlin/com/example/coupontracker/data/repository/CouponRepositoryImpl.kt`
- `app/src/test/java/com/example/coupontracker/data/repository/CouponRepositoryTest.kt`

### Why

Review found two core-flow regressions:

- owned OCR candidate extraction could run before the broad single-coupon guard
  and save a first plausible group from a multi-coupon screenshot,
- legacy backup restore could pass a JVM-null `fieldTrustJson` into Room after
  Gson deserialized an older backup without the new non-null field.

### What It Solves

- Owned OCR fast-path now requires ownership proof before returning a coupon.
  Multiple trusted groups are allowed only when exactly one centered modal group
  provides foreground proof; multi-card/code clusters without foreground proof
  fall back to review flow.
- `replaceAllCoupons` now backfills missing/blank `fieldTrustJson` before
  resetting ids or calling DAO insertion.
- Repository field-trust initialization is null-safe for legacy objects that
  bypass Kotlin constructor defaults.

### How Good It Is

Targeted safety fix. It preserves the intended foreground modal shortcut while
closing the path that let multi-card screenshots bypass review without unique
foreground proof.

### Remaining Risk

- The foreground proof threshold is heuristic (`MODAL` group centered in the
  middle band). Future detector/VLM regions should replace this with explicit
  active-card boundary proof when available.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.capture.OcrFirstCouponExtractorTest --tests com.example.coupontracker.data.repository.CouponRepositoryTest
```

## 2026-07-01 - Save Boundary And Trust Boundary RCA Fix

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestrator.kt`
- `app/src/test/java/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestratorTest.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/CouponFormViewModel.kt`
- `app/src/test/java/com/example/coupontracker/ui/viewmodel/CouponFormSavePolicyTest.kt`

### Why

Device evidence for the IKEA/Uber and Airtel rewards uploads showed that Gemma
verification rejected unsafe fallback evidence, but the app had already saved
real-looking coupon rows from weak full-image OCR or OCR preview fields. Rows
also showed uploaded OCR fields marked `USER_CONFIRMED`, which overstated weak
OCR trust.

### What It Solves

- `OcrFirstExtractionResult.success=false` is now a persistence boundary in
  `ScannerPostExtractionOrchestrator`. Failed full-image OCR is routed to the
  guarded review-only fallback instead of persisting the weak OCR coupon fields.
- Form save source selection is explicit and testable:
  - unchanged OCR baseline keeps OCR provenance,
  - changed OCR baseline becomes `USER_EDITED`,
  - manual/no-baseline form save remains `USER_EDITED`.

### How Good It Is

Scalable boundary fix. It moves protection before persistence and keeps trust
promotion tied to actual user edits instead of OCR/form plumbing.

### Remaining Risk

- Existing bad rows on a device are not automatically repaired by this code
  change. A data cleanup/backfill task is still needed if deployed devices
  already have uploaded OCR rows marked `USER_CONFIRMED`.
- The guarded fallback still persists a review placeholder when immediate-save
  mode is used. That is intentional; it must not persist extracted mixed fields.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.ui.viewmodel.ScannerPostExtractionOrchestratorTest --tests com.example.coupontracker.ui.viewmodel.CouponFormSavePolicyTest --tests com.example.coupontracker.data.repository.CouponRepositoryTest
```

### Follow-Up

- Extract scanner layout-route and guarded-fallback execution/save behavior.
- Move batch detection/extraction orchestration behind a use case or pipeline
  executor.
- Continue `TextExtractor` split with `StoreNameExtractor`,
  `CouponDescriptionExtractor`, and `ExpiryDateExtractor`.
- Add recurring screenshot/device regression checks for BigBasket,
  MakeMyTrip, Lenskart, and Leaf-style modal fixtures.

## 2026-06-28: Agent-Orchestrated Completion Slice

### Date

2026-06-28

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/ExtractCouponUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/GuardedFullImageFallbackUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/BatchCaptureOrchestrator.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/BatchCaptureItemProcessor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/ExpiryDateExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/TextExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchScannerViewModel.kt`
- Focused tests for guarded fallback, batch orchestration, use-case boundaries,
  expiry extraction, and existing TextExtractor behavior.

### Why

- The remaining architecture debt was concentrated in ViewModels executing
  route side effects and in `TextExtractor` owning too many rule families.
- `ExtractCouponUseCase` needed a typed path for crop-scoped OCR, not only a
  bitmap wrapper.
- Full-image fallback must stay review-safe while moving persistence/preview
  behavior out of UI code.

### What It Solves

- Guarded full-image fallback review coupon creation, URI persistence, and
  save/preview branching now live in `GuardedFullImageFallbackUseCase`.
- Batch per-item processing status, failure accounting, and progress callbacks
  now live in `BatchCaptureOrchestrator`.
- `ExtractCouponUseCase` now accepts typed bitmap and scoped-OCR requests,
  making it a better domain entry for future upload/crop routing.
- Expiry parsing now lives in `ExpiryDateExtractor`; `TextExtractor` keeps
  compatibility methods that delegate to it.

### How It Works

- `ScannerViewModel.scanWithGuardedFullImageFallback(...)` calls
  `GuardedFullImageFallbackUseCase` and only maps the returned result into UI
  state.
- `BatchScannerViewModel` maps selected images into `BatchCaptureInput`, then
  delegates the item loop to `BatchCaptureOrchestrator`.
- `ExtractCouponRequest.BitmapInput` runs OCR from bitmap;
  `ExtractCouponRequest.ScopedOcrInput` routes already-cropped OCR text through
  `OcrFirstCouponExtractor.extractFromOcr(...)`.
- `TextExtractor.extractExpiryDate(...)` and `parseExpiryDate(...)` preserve
  public compatibility while delegating to `ExpiryDateExtractor`.

### How Good It Is

Good. This removes more ViewModel orchestration and splits another large rule
family with tests. It is still not fully durable because scanner crop execution
and batch detection/extraction internals remain partly in ViewModels.

### Remaining Risk

- `ScannerViewModel` still owns detected-crop OCR field extraction and coupon
  construction.
- `BatchScannerViewModel` still owns region detection and crop extraction
  helpers after the per-item loop delegates.
- `TextExtractor` still needs store-name, description, and metadata splits.
- Full device/logcat regression is still required for real screenshot flows.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.domain.usecase.GuardedFullImageFallbackUseCaseTest --tests com.example.coupontracker.extraction.capture.BatchCaptureOrchestratorTest --tests com.example.coupontracker.domain.usecase.CouponUseCaseBoundaryTest --tests com.example.coupontracker.extraction.rules.CouponBlockSelectorTest --tests com.example.coupontracker.extraction.rules.ExpiryDateExtractorTest --tests com.example.coupontracker.util.TextExtractorTest --tests com.example.coupontracker.llm.JniFallbackContractTest
```

### Follow-Up

- Move detected-crop OCR field extraction/coupon construction behind an
  extraction use case.
- Move batch region detection/extraction helpers into the batch pipeline layer.
- Continue splitting `TextExtractor` store/description/metadata rules.
- Add recurring device screenshot regression checks before claiming the whole
  architecture is fully complete.

## 2026-06-28: Agent Roster Refactor Completion Pass

### Date

2026-06-28

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/DetectedCropCouponBuilder.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/BatchRegionExtractionRunner.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponMetadataExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/TextExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchScannerViewModel.kt`
- `docs/refactor/usecases/extract-coupon.md`
- Focused tests for detected-crop coupon building, batch region extraction, and
  metadata extraction.

### Why

- The agent roster called for finishing remaining architecture slices with
  crop-first extraction preserved and ViewModels thinned.
- `ScannerViewModel` still owned detected-crop OCR coupon construction and
  validation.
- `BatchScannerViewModel` still owned crop creation and pipeline/per-region
  extraction choice for already-isolated batch regions.
- `TextExtractor` still owned metadata rules after block and expiry splits.

### What It Solves

- Detected-crop OCR fields are now converted into validated/provisional coupons
  by `DetectedCropCouponBuilder`.
- Already-isolated batch regions are cropped, tracked, released, and routed
  through pipeline/per-region extraction by `BatchRegionExtractionRunner`.
- Category, rating, status, discount type, min/max purchase/discount, payment
  method, platform type, and usage limit now live in
  `CouponMetadataExtractor`.
- `docs/refactor/usecases/extract-coupon.md` now reflects typed
  `ExtractCouponRequest` inputs instead of calling the use case only a thin
  wrapper.

### How It Works

- `ScannerViewModel` still performs OCR and UI/persistence state, but delegates
  detected-crop coupon construction and provisional marking to
  `DetectedCropCouponBuilder`.
- `BatchScannerViewModel` still coordinates detection/isolation, then delegates
  accepted isolated regions to `BatchRegionExtractionRunner`.
- `TextExtractor.extractCouponInfoSync(...)` asks `CouponMetadataExtractor` for
  metadata and keeps public compatibility methods as delegates.

### How Good It Is

Good. This pass removes more rule and construction logic from ViewModels and
`TextExtractor` with focused tests. It remains incomplete at the ideal-flow
level because scanner OCR field extraction and batch region detection still need
separate owners.

### Remaining Risk

- `ScannerViewModel` still owns detected-crop OCR execution and telemetry.
- `BatchScannerViewModel` still owns region detection/isolation before the
  runner.
- `TextExtractor` still owns store-name and description extraction.
- Real device/logcat regression proof is still needed for known screenshot
  fixtures.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:compileDebugKotlin
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.capture.DetectedCropCouponBuilderTest --tests com.example.coupontracker.extraction.capture.BatchRegionExtractionRunnerTest --tests com.example.coupontracker.extraction.rules.CouponMetadataExtractorTest --tests com.example.coupontracker.util.TextExtractorTest --tests com.example.coupontracker.ui.viewmodel.ScannerViewModelDateParsingTest
```

### Follow-Up

- Move detected-crop OCR execution into an extraction runner/use case.
- Move batch region detection/isolation into the batch extraction layer.
- Split store-name and description rules from `TextExtractor`.
- Build recurring screenshot/device regression around BigBasket, MakeMyTrip,
  Lenskart, Leaf-style modals, and crop OCR blank cases.

## 2026-06-28: Final Agent Roster Refactor And Test Stability Pass

### Date

2026-06-28

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/DetectedCropFieldExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/BatchRegionIsolationCoordinator.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/StoreNameExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/TextExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/debug/ExtractionDebugModels.kt`
- `app/src/test/resources/robolectric.properties`
- Focused tests for crop OCR field extraction mapping, batch region isolation,
  and store-name extraction.

### Why

- The remaining agent-roster tasks were to keep thinning ViewModels, split
  remaining deterministic rules, and make test proof reliable.
- `ScannerViewModel` still owned detected-crop OCR execution and the
  `FieldExtractionResult` type.
- `BatchScannerViewModel` still owned OCR-to-region-isolation policy.
- `TextExtractor` still owned store-name scoring and wallet-noise penalties.
- Full unit tests were unstable because Robolectric tried to instantiate the
  Hilt production application in unit tests.

### What It Solves

- `DetectedCropFieldExtractor` now owns crop OCR execution, fallback OCR,
  `FieldExtractionResult`, `LlmProgress`, OCR span mapping, and conversion to
  `DetectedCropFieldExtraction`.
- `BatchRegionIsolationCoordinator` now owns batch OCR, region detection,
  fallback/full-image filtering, and review-safe crop-isolation failure
  decisions.
- `StoreNameExtractor` now owns store-name extraction and scoring while
  `TextExtractor.extractStoreName(...)` remains a compatibility delegate.
- Unit-test Robolectric now uses plain `android.app.Application`, keeping Hilt
  integration in `androidTest` and preventing missing generated Hilt app class
  failures in JVM tests.

### How It Works

- `ScannerViewModel` passes the detected crop bitmap to
  `DetectedCropFieldExtractor`, then keeps routing, UI state, preview/save, and
  analytics behavior.
- `BatchScannerViewModel` delegates OCR/detection/isolation to
  `BatchRegionIsolationCoordinator`, then delegates accepted isolated regions
  to `BatchRegionExtractionRunner`.
- `TextExtractor` asks `StoreNameExtractor` for store candidates and keeps the
  public method stable for existing callers.
- `app/src/test/resources/robolectric.properties` sets
  `application=android.app.Application`.

### How Good It Is

Good. The code is significantly more modular and all required local checks now
pass. It is not fully durable yet because description extraction remains inside
`TextExtractor` and real device/logcat regression still requires a connected
phone.

### Remaining Risk

- `TextExtractor` still owns description extraction.
- `ScannerViewModel` still owns UI/persistence orchestration around extraction
  results.
- `BatchScannerViewModel` still wires detector dependencies and UI progress.
- Device verification is blocked until `adb devices` shows a connected phone.

### Tests/Evidence

```bash
/Users/C/Library/Android/sdk/platform-tools/adb devices
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:compileDebugKotlin
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.capture.BatchRegionIsolationCoordinatorTest --tests com.example.coupontracker.ui.viewmodel.OcrSpanMappingTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

`adb devices` returned no connected devices, so device install/logcat/DB proof
is not complete in this pass.

### Follow-Up

- Connect phone and run install plus DB/logcat regression checks for BigBasket,
  MakeMyTrip, Lenskart, Leaf-style modals, and crop-OCR-blank cases.
- Split `CouponDescriptionExtractor` from `TextExtractor`.
- Continue reducing ViewModel UI/persistence orchestration in smaller slices.

## 2026-06-28 - Scanner And Batch ViewModel Final Thinning Pass

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestrator.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchDetectorInitializer.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchProcessingReadinessHandler.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchScannerProgressMapper.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/BatchSelectedImageManager.kt`
- Focused tests for scanner post-route handling and batch selection/readiness/progress helpers.

### Why

- `ScannerViewModel` no longer owned route execution after the previous pass,
  but it still owned most post-route UI/save/preview behavior.
- `BatchScannerViewModel` no longer owned image extraction, but it still owned
  selection construction, detector initialization, readiness telemetry, and
  progress mapping.
- These responsibilities made the ViewModels heavier than the target
  architecture and harder to test without constructing full screen flows.

### What It Solves

- `ScannerPostExtractionOrchestrator` now owns single-scan post-route handling:
  detected-crop coupon processing, layout coupon preview/save states,
  guarded full-image review fallback, OCR fallback presentation, and save-result
  UI mapping.
- `BatchSelectedImageManager` now owns URI deduplication, display-name lookup,
  MIME resolution, PDF insertion, and selection-order assignment.
- `BatchDetectorInitializer` now owns two-stage detector construction and the
  initial notice/error decision when the OCR fallback is available.
- `BatchProcessingReadinessHandler` now owns processing-readiness decisions plus
  detector telemetry effects.
- `BatchScannerProgressMapper` now owns conversion between UI selected images
  and batch capture/progress models.

### How It Works

- `ScannerViewModel` calls `ExtractCouponUseCase.routeSingleScan(...)`, logs
  route events, then delegates the `SingleScanExtractionOutcome` to
  `ScannerPostExtractionOrchestrator`.
- The scanner orchestrator writes only through a small `Sink` interface for
  pending preview, pending multi-preview, last extraction result, and UI state.
- `BatchScannerViewModel` still owns screen state and coroutine launching, but
  delegates deterministic helper work to small UI-layer collaborators.
- The batch ViewModel now wires selected images into `BatchCaptureOrchestrator`
  using mapper helpers instead of inline conversion logic.

### How Good It Is

Good architectural improvement. The two ViewModels are materially lighter:
`ScannerViewModel` dropped from roughly 1,252 LOC to roughly 936 LOC, and
`BatchScannerViewModel` dropped from roughly 524 LOC to roughly 382 LOC. This
is still not a pure domain orchestration model: both ViewModels intentionally
retain screen state, coroutine lifetime, and user-action entry points.

### Remaining Risk

- `ScannerPostExtractionOrchestrator` is still a UI-layer orchestrator, not a
  pure domain use case. It reduces ViewModel size but does not make scanner
  persistence/presentation domain-pure.
- `BatchScannerViewModel` still owns the batch processing coroutine and final
  UI state updates around `BatchCaptureOrchestrator`.
- Real screenshot/device regression proof is still required after this
  structural refactor.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.ui.viewmodel.ScannerPostExtractionOrchestratorTest --tests com.example.coupontracker.ui.viewmodel.BatchSelectedImageManagerTest --tests com.example.coupontracker.ui.viewmodel.BatchScannerProgressMapperTest --tests com.example.coupontracker.ui.viewmodel.BatchProcessingReadinessHandlerTest
```

The first focused run exposed a real source issue: `PendingPreview` existed as
both a private scanner type and a shared orchestrator type. The private copy was
removed so scanner and orchestrator use one internal model. The same verification
also exposed a test-only JVM setter clash and a plain-JVM Android `Uri` issue;
both were fixed before the focused tests passed.

## 2026-06-28 - Gemma Field-Label Root Cause Logging And Anchor Preservation

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/model/GemmaVisionCouponModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionFieldLabelReader.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/model/GemmaVisionCouponModelTest.kt`

### Why

- Phone evidence for the IDFC FIRST Bank modal showed Gemma was installed and
  running, but the layout pass timed out, OCR-targeted fallback crop was broad,
  and field-label parsing ended at confidence `0.00` with `UNKNOWN` code/expiry
  states.
- The likely root loss was before merge: field-label OCR anchor compaction kept
  coupon-keyword lines but could drop store/title lines such as `IDFC FIRST
  BANK` and `Monthly Interest` when `No code needed` was present.
- Successful raw Gemma field-label JSON was not logged or saved on rejected
  merges, so later debugging had to infer the raw model response from parsed
  state.

### What It Solves

- Field-label prompts now use a field-label-specific OCR anchor mode that
  preserves high-signal store/title lines along with coupon-state anchors.
- Gemma field-label runs now log exact compact OCR anchors for field-label mode.
- Gemma field-label raw JSON is logged after the model returns, and low
  confidence/review-only JSON is logged again as a rejected response.
- `debugVisionEvidence` now stores raw field-label JSON when confidence is below
  the merge threshold, making `confidence=0` failures auditable from the DB.

### How It Works

- `GemmaVisionCouponModel.isFieldLabelPrompt(...)` detects compact field-label
  prompts by schema tokens such as `cs`, `es`, and `NO_CODE_NEEDED`.
- `compactOcrAnchors(..., preserveFieldLabelContext = true)` prepends likely
  field-label context lines before coupon-keyword anchors, using conservative
  title/all-caps/short-label heuristics and existing UI-noise filtering.
- `VisionFieldLabelReader` logs `GEMMA_FIELD_LABEL_OCR_ANCHORS`,
  `GEMMA_FIELD_LABEL_RAW`, and `GEMMA_FIELD_LABEL_REVIEW_ONLY` when relevant.
- `VisionEvidenceMergePolicy` includes `rawVisionJson` in debug evidence for
  rejected/low-confidence field-label merges.

### How Good It Is

Good root-cause instrumentation and input-contract fix. It does not force IDFC
or any merchant-specific result. It improves the evidence Gemma receives and
captures the raw model output needed to explain future low-confidence failures.

### Remaining Risk

- Layout Gemma can still time out at `45_000ms`; this change makes fallback
  field-label input better but does not solve layout latency.
- Broad OCR-targeted fallback crops can still include background noise.
- Device proof still requires reinstalling and re-verifying the same IDFC modal
  to confirm the new anchors and raw JSON appear in logcat/DB.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.model.GemmaVisionCouponModelTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
```

## 2026-06-28 - OCR Fallback Crop Multi-Section Guard

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

- A multi-card voucher screenshot can lose active-card ownership when Gemma
  layout times out or is rejected.
- The OCR-targeted fallback crop can then span more than one coupon section and
  include multiple plausible codes, making it unsafe to treat as a trusted crop.
- The observed failure was correctly saved for review, but the first weak point
  was still architectural: fallback crop isolation did not prove a single active
  card boundary before field-label merge.

### What It Solves

- OCR-targeted fallback crops now carry ambiguity evidence when boxed OCR inside
  the crop shows multiple code-like tokens or repeated coupon section markers.
- Ambiguous OCR fallback crops remain available for Gemma field-label evidence
  and debugging, but cannot become `VISION_VERIFIED`.
- Debug evidence now preserves the layout failure attempt, fallback crop summary,
  ambiguity reason, pixel crop, and raw field-label JSON for ambiguous fallback
  merges.

### How Good It Is

Good review-safety fix for the latest multi-card failure class. It is generic:
it does not depend on merchant names, exact screenshot dimensions, fixed Zepto
coordinates, timeout changes, or trusting Gemma harder. It preserves crop-first
behavior by still using the isolated fallback crop as provisional evidence.

### Remaining Risk

- The fallback crop may still be broad; this change prevents trust, not broad
  crop creation.
- The ambiguity heuristic is intentionally conservative and code/marker based;
  screenshots with several card sections but no repeated markers or code-like
  tokens may still need layout/card-boundary improvements.
- Device proof for the exact failing screenshot still requires reinstalling and
  re-running the phone scenario.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
```

## 2026-06-28 - OCR Fallback Requires Positive Boundary Proof

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

- Final review rejected the first OCR fallback guard because it only looked for
  negative ambiguity signals such as multiple code-like tokens, competing codes,
  or repeated marker rows.
- Absence of those signals does not prove that the OCR-targeted fallback crop is
  bounded to one active coupon card after Gemma layout timeout or rejection.

### What It Solves

- OCR-targeted fallback crops now remain provisional unless their debug evidence
  explicitly proves a single-card boundary.
- The current OCR-only fallback preparer records
  `singleCardBoundaryProven=false`, even when `ambiguous=false`, because OCR
  anchor targeting alone is not layout proof.
- Ambiguous fallback behavior is preserved: multi-code or repeated-marker
  fallback crops still record the raw/summarized ambiguity evidence and remain
  review-only.

### How It Works

- `VisionCropPreparer` writes `singleCardBoundaryProven=false` into
  `ocrTargetedFallback` evidence for OCR-derived fallback crops.
- `VisionEvidenceMergePolicy` treats `ocr_targeted_fallback` as review-only
  unless `ocrTargetedFallback.singleCardBoundaryProven` is explicitly `true`.
- Rejected fallback merges include both `ambiguousOcrFallback` and
  `singleCardBoundaryProven` in `debugVisionEvidence`, and preserve raw field
  label JSON for audit.

### How Good It Is

Good corrective safety fix. It closes the review gap without hardcoding
merchant names, CAFE50/CREDBASS, screenshot dimensions, crop percentages,
timeouts, thresholds, or stronger Gemma trust. It preserves crop-first behavior
by still letting the fallback crop provide review/debug evidence.

### Remaining Risk

- No current OCR fallback producer can prove a positive single-card boundary, so
  these fallback merges are intentionally review-only until a future layout or
  card-boundary detector supplies that proof.
- This prevents false trust after layout failure, but it does not make broad OCR
  fallback crops narrower.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
git diff --check
```

## 2026-06-29 - Android Smoke Report Logcat Recovery

### Files Changed

- `app/src/androidTest/java/com/example/coupontracker/extraction/ExtractionSmokeTest.kt`
- `scripts/run_android_extraction_smoke.sh`

### Why

- The Lenskart Android extraction smoke test could pass on-device, but the
  shell harness could still fail to fetch `extraction_smoke_report.json` from
  the app sandbox after instrumentation cleanup.
- That left the run dependent on manual logcat inspection even though the test
  had already built the structured report.

### What It Solves

- The smoke test now emits the structured JSON report to logcat in stable
  chunks after writing the sandbox file.
- The shell harness still prefers `adb pull`, but if that fails it reconstructs
  the report from the newest Gradle-captured logcat file and writes the same
  local report destination.

### How It Works

- `ExtractionSmokeTest` logs compact report JSON as
  `EXTRACTION_SMOKE_REPORT_CHUNK index/total:payload` records.
- `scripts/run_android_extraction_smoke.sh` finds the latest matching
  instrumentation logcat file, reassembles all chunks, validates the JSON, and
  pretty-prints it to `build/extraction-eval/android_smoke_report.json`.

### How Good It Is

Good harness hardening. It does not change coupon extraction behavior or
runtime trust decisions; it only preserves evidence when the device-side report
file is unavailable after a completed instrumentation run.

### Remaining Risk

- Connected-device verification of the fallback path is still pending because
  the device was no longer visible to Gradle after the change.
- Recovery depends on Gradle retaining a local logcat file for the test run.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:compileDebugAndroidTestKotlin
PATH=/Users/C/Library/Android/sdk/platform-tools:$PATH ./scripts/run_android_extraction_smoke.sh
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

## 2026-06-29 - Gemma Field-Label Terminal Evidence

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/VisionFieldLabelReader.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VerifyCouponWorker.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`

### Why

- The second-pass Gemma field-label call could time out, be cancelled, or throw
  before raw JSON existed, leaving only generic worker failure state.
- That made it hard to prove whether Gemma started, which crop/source it used,
  and which crop OCR text was available at the terminal failure point.

### What It Solves

- Field-label attempts now log an explicit start line with coupon id, crop
  source, crop dimensions, pixel crop, and crop OCR length.
- Timeout, cancellation, and model-call failures return structured
  `VisionFieldLabelReadResult.Failure` records with stage names instead of
  falling through to generic worker loss.
- Persisted `debugVisionEvidence` for field-label failures keeps the crop
  source, pixel crop, layout attempt, raw vision JSON when present, and raw crop
  OCR text.

### How Good It Is

Bounded observability fix. It does not change Gemma timeout values, crop
selection trust, Room models, or UI behavior. It preserves crop-first
verification and keeps OCR-targeted fallback review-only unless existing crop
proof says otherwise.

### Remaining Risk

- Android cancellation is now recorded as a field-label failure if it happens
  inside the model call. That gives terminal evidence, but a broader worker
  cancellation outside that call still follows the worker cancellation path.
- This makes failures diagnosable; it does not make Gemma more reliable.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

## 2026-06-29 - Field Trust Boundary For OCR Guesses

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/data/model/Coupon.kt`
- `app/src/main/kotlin/com/example/coupontracker/data/model/FieldTrustSnapshot.kt`
- `app/src/main/kotlin/com/example/coupontracker/data/local/CouponDatabase.kt`
- `app/src/main/kotlin/com/example/coupontracker/data/local/CouponDao.kt`
- `app/src/main/kotlin/com/example/coupontracker/di/DatabaseModule.kt`
- `app/src/main/kotlin/com/example/coupontracker/data/repository/CouponRepositoryImpl.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/model/CouponUiMapper.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/components/CouponItem.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/details/CouponDetailScreen.kt`
- Field trust, repository, migration, and vision merge tests.

### Why

- Phone evidence showed a PUMA coupon saved/displayed as `PUI` after OCR/rules
  selected a weak store candidate before Gemma could repair it.
- The root issue was not merchant spelling or Gemma availability. The pipeline
  promoted weak OCR strings into user-visible truth without field-level
  provenance.

### What It Solves

- Coupons now have `fieldTrustJson`, a compact per-field trust/provenance record
  for store, description, redeem code, and expiry.
- OCR capture/cleanup values initialize as `OCR_GUESS`; user edits become
  `USER_CONFIRMED`; accepted vision/crop evidence can upgrade fields to
  `VISION_VALUE_VERIFIED`, `VISION_STATE_VERIFIED`, or `OCR_VERIFIED`.
- Repository merge preserves stronger existing trust over weaker incoming OCR
  guesses.
- UI card/detail surfaces label guessed stores as possible values and do not
  make OCR-guess codes directly copyable when the coupon still needs review.

### How It Works

- `FieldTrustSnapshot` serializes field trust into JSON so the schema grows by
  one column instead of several field-specific columns.
- Room migration `16 -> 17` adds `fieldTrustJson TEXT NOT NULL DEFAULT '{}'`.
- `CouponRepositoryImpl.saveOrMergeCoupon(...)` initializes OCR-origin coupons
  as guesses and preserves stronger trust during dedupe/merge.
- `VisionEvidenceMergePolicy` upgrades trust only when field-label evidence is
  accepted, crop-backed, and not review-only.

### How Good It Is

Good first root-cause slice. It does not yet replace every extractor with
ranked candidate objects, but it changes the save/display contract so weak OCR
values can stay representable as guesses instead of clean truth.

### Remaining Risk

- Store/code extractors still return selected values rather than full ranked
  candidate lists with boxes and ambiguity metadata.
- Existing saved coupons only gain trust metadata when rewritten or migrated by
  future cleanup flows; old rows start with `{}`.
- UI copy uses direct English labels for this first pass and can later move to
  string resources/localization.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.data.model.FieldTrustSnapshotTest --tests com.example.coupontracker.data.repository.CouponRepositoryTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
```

## 2026-06-29 - Gemma Layout Timeout Bounded Runtime Fix

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/llm/gemma/GemmaVisionRuntime.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/model/GemmaVisionCouponModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionVerificationConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/model/GemmaVisionCouponModelTest.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`

### Why

- Phone logcat showed the full-image Gemma layout pass returning after the
  45-second coroutine timeout boundary, then being rejected as timed out.
- MediaPipe inference is a blocking future call, so coroutine timeout alone is
  not a reliable stage boundary for layout inference.

### What It Solves

- Layout now uses a dedicated fast Gemma profile: smaller image edge and a
  runtime-level response timeout below the old 45-second failure boundary.
- Gemma runtime acquisition is prepared before the layout inference budget, so
  cold initialization is not mixed with layout generation time.
- Runtime logs terminal stage timing for lock wait, session creation, bitmap
  scale, MPImage bridge, enqueue, wait, completion, and timeout.
- Layout failure evidence is classified as `layout_timeout`,
  `layout_cancelled`, `layout_parse_failed`, or `layout_failed`.

### How Good It Is

Good bounded reliability fix. It does not pretend Gemma will always finish on
device, and it does not let late/failed Gemma output overwrite exact OCR fields.
It makes the layout pass faster and gives enough stage evidence to tune model
performance honestly.

### Remaining Risk

- Device timing still needs a live PUMA/PUI verification run to confirm the
  384px/35s layout profile is sufficient on the Moto G82.
- True warm inference is not added here; the runtime is prepared, but no dummy
  vision generation is run before verification.
- Field-label inference still uses the broader crop profile and existing
  90-second timeout because it reads exact field states after crop isolation.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.model.GemmaVisionCouponModelTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
```

## 2026-06-30 - Field Label Cancellation Propagation

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/VisionFieldLabelReader.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`

### Why

- `VisionFieldLabelReader` treated every `CancellationException` as a normal
  field-label failure. That allowed external WorkManager coroutine cancellation
  to flow back as a review failure and let the worker complete as success.

### What It Solves

- Field-label `TimeoutCancellationException` still becomes structured
  `field_label_timeout` evidence for review.
- External coroutine cancellation now propagates out of the reader so
  `VerifyCouponWorker` can use its cancellation handler and rethrow.

### How Good It Is

Narrow fix for the review finding. It changes only field-label read
cancellation classification and does not alter field trust or user-edit
behavior.

### Remaining Risk

- The worker still records an interrupted cleanup status before rethrowing
  cancellation. That behavior already existed and was not changed here.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
```

## 2026-06-30 - User Edit Field Trust Confirmation

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/data/repository/CouponRepositoryImpl.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/CouponFormViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/AddCouponViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ManualEntryViewModel.kt`
- `app/src/test/java/com/example/coupontracker/data/repository/CouponRepositoryTest.kt`

### Why

- Field-trust UI gates OCR guesses, but edited scanned coupons could preserve
  `OCR_GUESS` trust if the save path updated the row directly or carried the
  scan's OCR extraction source forward.

### What It Solves

- Repository insert/update now applies field-trust initialization consistently.
- Reviewed, added, and manually entered coupons are explicitly saved with
  `Coupon.ExtractionSource.USER_EDITED`.
- Existing user-edit flows get a repository-level backstop, so stale
  `OCR_GUESS` trust is upgraded to `USER_CONFIRMED` before persistence.
- OCR capture/import paths remain OCR guesses because they do not mark the
  coupon as user-edited.

### How Good It Is

Narrow review-fix slice. It keeps trust promotion tied to explicit user-save
flows rather than inferring intent from arbitrary field changes, which avoids
misclassifying worker/model updates as user confirmation.

### Remaining Risk

- Generic callers that invoke `updateCoupon` without setting
  `USER_EDITED` still cannot be distinguished from background updates. Future
  edit APIs should make user intent explicit instead of relying on inference.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.data.repository.CouponRepositoryTest
```

## 2026-06-30 - AI Orch Product Company Operating Model

### Files Changed

- `docs/agents/README.md`
- `docs/agents/orchestration-workflow.md`
- `docs/agentic-build-agents.md`
- `docs/agents/templates/evidence-packet.md`
- `docs/agents/templates/product-spec.md`
- `docs/agents/templates/qa-plan.md`
- `docs/agents/templates/decision-record.md`
- `scripts/check_agent_framework.py`

### Why

- AI Orch had strong engineering evidence gates, but it still read like a set of
  helper-agent instructions instead of an accountable software product company
  operating model.
- Future runs needed explicit product intent, engineering ownership, QA,
  release decision, documentation, and postmortem responsibilities.

### What It Solves

- Adds product intake, engineering ownership, QA, release decision, postmortem,
  handoff, and definition-of-done gates to orchestration.
- Adds an ownership matrix mapping Product, Engineering, QA, Release,
  Evidence/Observability, Knowledge Base, and Support/Postmortem to artifacts
  and approval responsibility.
- Adds product spec, QA plan, and decision record templates.
- Extends evidence packets with customer impact, release blocker status,
  artifact links, rollback evidence, monitoring, and owner signoff.
- Extends the static framework check so these product-company gates cannot be
  removed silently.

### How Good It Is

Good process hardening. It does not change Android runtime behavior, but it
makes future AI Orch work more like a real product engineering organization:
scoped product problem, owner, design, QA, release decision, and learning loop.

### Remaining Risk

- The model is still documentation/static-check enforced. It cannot guarantee a
  future agent reasons well; it can only make missing gates visible.
- Real enforcement still depends on the orchestrator rejecting incomplete
  handoffs.

### Tests/Evidence

```bash
python3 scripts/check_agent_framework.py
git diff --check
```

## 2026-06-30 - Gemma Field-Label Timeout Budget Alignment

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionVerificationConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionFieldLabelReader.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`

### Why

- Live PID-only logcat for uploaded coupon `couponId=17` showed Gemma field
  labeling completing after about `106019ms`, while `VisionFieldLabelReader`
  timed out at `90000ms`.
- The Gemma runtime stage was allowed to wait `130000ms`, but the field-label
  reader used an independent shorter coroutine timeout. That caused a completed
  Gemma result to be classified as `field_label_timeout`, leaving OCR review
  truth saved as `cleanupStatus=FAILED`.
- Tesseract also failed, but ML Kit still produced crop OCR, so Tesseract was
  secondary for this incident.

### What It Solves

- Field-label verification now has one stage budget contract:
  `FIELD_LABEL_RESPONSE_TIMEOUT_MS = 130000ms`.
- The outer reader coroutine timeout is derived from that response budget plus a
  small grace window instead of racing the runtime with a shorter timeout.
- The reader passes the field-label response timeout into `GemmaVisionCouponModel`
  explicitly, so runtime logs and reader behavior use the same stage budget.
- Runtime `TimeoutException` is classified as `field_label_timeout` with crop
  OCR evidence, while external coroutine cancellation still rethrows.

### How Good It Is

Good orchestration-envelope fix. It does not merely increase a timeout; it
removes the two-clock mismatch that made Gemma finish too late for the caller.
It preserves bounded verification and review fallback when the runtime itself
times out.

### Remaining Risk

- Slow devices may still exceed `130000ms`; those cases should remain review
  failures with crop OCR evidence rather than clean verification.
- The broad OCR-targeted fallback crop for this coupon still needs field-level
  evidence review before any OCR value becomes trusted.
- Device proof requires reinstalling the updated APK and re-running a similar
  Airtel/Postpaid upload.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.model.GemmaVisionCouponModelTest
```

## 2026-06-30 - MakeMyTrip Foreground Modal Boundary Proof

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponTextBlocks.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponBlockSelector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponCodeExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponDescriptionExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/rules/CouponCodeExtractorTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/util/TextExtractorTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/rules/CouponBlockSelectorTest.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

- Live evidence for uploaded coupon `couponId=18` showed the visible foreground
  coupon as `MAKEMYTRIP FLIGHTS`, `Flat 15% off*`, code `FLYMART`, and
  `Book Now!`.
- The app saved `storeName=MAKEMYTRIP`, `description=OPEN N NOW >`, and an empty
  code because OCR mixed the foreground modal with background voucher cards.
- The previous verifier correctly refused to trust the mixed OCR fallback, but
  there was no deterministic way to prove the foreground modal boundary when
  Gemma layout did not produce a trusted crop.

### What It Solves

- Store-block selection now prefers the foreground modal occurrence when the
  store is followed by a nearby offer, standalone alpha code, and CTA, while
  penalizing background scratch-card context.
- Alpha-only codes such as `FLYMART` are accepted only when bracketed by offer
  context before the token and action context after it.
- OCR variants of `NO CODE NEEDED`, `OPEN N NOW`, `CLAIM IOW`, `Book Now`, and
  `I'll use it later` are classified as state/action noise instead of coupon
  descriptions.
- OCR-targeted fallback now records `singleCardBoundaryProven=true` only for a
  compact store/offer/code/action cluster with no ambiguity. Ambiguous or
  unproven fallback crops remain review-only.
- Vision merge can accept exact foreground OCR evidence when that boundary proof
  is present, without letting Gemma invent code text.
- False-positive guardrails cover generic alpha modal tokens and fallback crops
  that also contain a competing background code.

### How Good It Is

Good targeted architecture fix. It is not a MakeMyTrip string correction and it
does not loosen the general mixed-card guard. The fix adds a reusable
foreground-modal proof contract and keeps the existing safety default for
uncertain crops.

### Remaining Risk

- Device proof is still required by reinstalling the updated APK and re-running
  the same upload/screenshot path.
- The two-stage detector asset is still a placeholder, so this improves the OCR
  fallback lane but does not replace the real detector lane.
- Boundary proof is based on OCR geometry and text clustering, not visual border
  detection; very noisy OCR may still require manual review.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.rules.CouponCodeExtractorTest --tests com.example.coupontracker.util.TextExtractorRobolectricTest --tests com.example.coupontracker.extraction.rules.CouponBlockSelectorTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
```

## 2026-06-30 - Ambiguous OCR Fallback Must Not Preserve Background Primary Fields

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

- Live device evidence for uploaded coupon `couponId=19` showed the active
  foreground modal as `BE 10X`, `Free AI Webinar`, `NO CODE NEEDED`, and
  `Claim Now`.
- `MAKEMYTRIP FLIGHTS` and `FLYMART` were only dimmed background-card text, but
  the saved row still kept `storeName=MAKEMYTRIP` and a mixed MakeMyTrip/BE 10X
  description after verification failed.
- Gemma layout timed out, then OCR-targeted fallback recorded
  `ambiguous=true` and `singleCardBoundaryProven=false`. Merge correctly kept
  the coupon review-only, but it still preserved the pre-vision OCR baseline
  store/description as primary fields.

### What It Solves

- Vision merge now treats ambiguous or unproven `ocr_targeted_fallback` crops as
  unsafe for preserving current OCR store/description.
- In that review-only state, merge may use OCR-supported vision store/description
  from the fallback crop, but otherwise demotes primary store to
  `Unknown Store` and description to `Needs review`.
- This is evidence-state based, not a MakeMyTrip or BE 10X brand patch.
- Exact code rules are unchanged: codes still require exact OCR support, and
  `NO_CODE_NEEDED` remains a state only when visible no-code evidence exists.

### How Good It Is

Good containment at the save/review boundary for the observed failure. It does
not fix the first loss itself, which is still Gemma layout timeout and lack of a
proven active-modal crop, but it prevents background OCR baseline fields from
remaining visible as if they were primary truth after the fallback is rejected.

### Remaining Risk

- Device proof still requires reinstalling the APK and re-uploading the same
  BE 10X/MakeMyTrip screenshot path.
- The baseline OCR save path can still temporarily create a wrong provisional
  store before the verification worker runs; this fix prevents the failed vision
  merge from preserving that wrong value as the final review row.
- Field-trust cleanup for already-stale `USER_CONFIRMED` snapshots remains a
  separate persistence/edit-flow concern.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

## 2026-06-30 - OCR Geometry Recovery For Foreground No-Code Modals

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponTextBlocks.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionVerificationConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

- The previous fix prevented background `MAKEMYTRIP` OCR from remaining primary
  truth after an ambiguous fallback, but it did not recover the foreground
  `BE 10X` no-code modal when Gemma layout timed out.
- The OCR fallback crop was anchored on the already-polluted saved baseline
  coupon. If that baseline said `MAKEMYTRIP`, fallback crop selection could not
  independently rediscover the foreground `BE 10X` modal.
- Existing OCR modal-boundary proof expected a store/offer/code/action cluster,
  which works for code coupons such as `FLYMART` but excludes foreground
  no-code coupons such as `BE 10X / Free AI Webinar / NO CODE NEEDED`.

### What It Solves

- `VisionCropPreparer` now tries an OCR-box foreground no-code modal cluster
  when no exact current code is available.
- The proof is generic: compact store-like heading, offer line, visible
  `NO CODE NEEDED`, and CTA/action line, selected by OCR geometry rather than
  the polluted saved store.
- Proven OCR fallback crops now carry `layoutState=MODAL_FOREGROUND`.
- `Free` is recognized as generic offer text, so `Free AI Webinar` can
  participate in no-code modal proof without a BE 10X brand rule.
- Gemma layout response timeout is raised from 35s to 60s now that unsafe
  fallback preservation is blocked, reducing premature layout cancellation
  without depending on Gemma as final text authority.
- Merge tests cover proven no-code modal recovery into
  `VISION_VERIFIED`, `CLEANED`, `codeState=NO_CODE_NEEDED`, and no MakeMyTrip
  primary fields.

### How Good It Is

Good targeted recovery fix for the Gemma-timeout lane. It still preserves the
stronger safety rule: if the no-code modal cluster cannot be proven from OCR
geometry, the coupon stays review-only and background fields are not promoted.

### Remaining Risk

- Device proof is still required by reinstalling the updated APK and re-running
  the same BE 10X/MakeMyTrip screenshot upload.
- OCR geometry can fail if ML Kit boxes are badly fragmented or miss the CTA.
- This does not make Gemma faster; it gives Gemma a larger layout budget and
  gives OCR fallback a safer recovery path when Gemma still times out.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

## 2026-07-01 - AI Orch Modularity Slice For Fallback Policy And Deterministic Cleanup

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/OcrTargetedFallbackBoundaryPolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/DeterministicVerificationCleanupUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VerifyCouponWorker.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/CouponVerificationScheduler.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/vision/OcrTargetedFallbackBoundaryPolicyTest.kt`
- `app/src/test/java/com/example/coupontracker/domain/usecase/DeterministicVerificationCleanupUseCaseTest.kt`
- `app/src/test/java/com/example/coupontracker/worker/CouponVerificationSchedulerTest.kt`

### Why

- AI Orch/static architecture review flagged worker-level policy bloat:
  `VisionCropPreparer` was doing OCR fallback trust decisions, and
  `VerifyCouponWorker` was doing deterministic OCR cleanup.
- Those decisions need to scale across coupon shapes. Worker classes should
  orchestrate IO, crops, and WorkManager state, not own reusable extraction or
  cleanup policy.

### What It Solves

- OCR-targeted fallback ambiguity, single-card boundary proof, no-code
  ownership proof, and fallback debug evidence now live in
  `OcrTargetedFallbackBoundaryPolicy`.
- `VisionCropPreparer` now prepares crops and delegates trust/evidence
  decisions, making future exact-code and expiry ownership policy extensions
  possible without adding more worker branches.
- Deterministic OCR cleanup now lives in
  `DeterministicVerificationCleanupUseCase`.
- `VerifyCouponWorker` now asks the domain use case for deterministic cleanup
  and remains focused on WorkManager orchestration, model availability, crop
  preparation, field-label reading, failure handling, and repository writes.
- `CouponVerificationScheduler` now exposes `observeCouponVerificationState`
  and a typed `CouponVerificationQueueState`, backed by WorkManager coupon tags.
  ViewModels can now consume queue truth directly instead of inferring only from
  persisted `cleanupStatus`.

### How Good It Is

Good modularity slice. It preserves behavior while moving two policy-heavy
areas into directly testable modules. It does not complete the full scalable
candidate contract yet; it makes the next ownership/candidate slices safer to
implement.

### Remaining Risk

- `VisionMergeDecision.build` remains a hotspot and should be split further
  into store/code/expiry helper decisions after full regression tests.
- Full `CouponOwnershipResult` consumption is still limited mostly to proven
  no-code groups. Exact-code and expiry candidates still need owned-candidate
  contracts before repository trust policy should be generalized.
- User-visible queued/running Gemma state still needs a scheduler observation
  UI/viewmodel wiring; the scheduler API now exists.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.vision.OcrTargetedFallbackBoundaryPolicyTest --tests com.example.coupontracker.domain.usecase.DeterministicVerificationCleanupUseCaseTest --tests com.example.coupontracker.worker.CouponVerificationSchedulerTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
```

## 2026-07-01 - AI Orch Scanner Refresh And Hotspot Reduction

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/util/CouponInputManager.kt`

### Why

- Safe static scanner refresh showed current hotspots after the prior AI Orch
  slices:
  - `mergeFieldLabels` remained the largest extraction/worker hotspot.
  - `processCouponFromBitmap` still mixed multi-coupon screenshot routing,
    barcode routing, and OCR-first extraction.
  - The previously reported `buildDeterministicCleanedCoupon` worker hotspot
    was stale; source now has `DeterministicVerificationCleanupUseCase.clean`.

### What It Solves

- `VisionMergeDecision` now owns vision merge decision state: selected fields,
  code/expiry/layout states, review requirement, extraction source, run path,
  trust JSON, and fallback-boundary diagnostics.
- `VisionEvidenceMergePolicy.mergeFieldLabels` now delegates field decision
  construction and remains focused on final coupon evidence/copy.
- `CouponInputManager.processCouponFromBitmap` now delegates multi-coupon
  screenshot handling to `routeMultiCouponBitmapIfNeeded`, keeping the primary
  method closer to top-level routing.

### Scanner Evidence

Safe command shape used:

```bash
CBM_CACHE_DIR=/private/tmp/cbm-cache /Users/C/Documents/codebase-memory-mcp-main/build/c/codebase-memory-mcp cli index_repository '{"repo_path":"/Users/C/Documents/coupontracker-qwen"}'
```

Result:

```text
incremental changed files: 7
nodes: 19,346
edges: 73,879
cache: /private/tmp/cbm-cache
repo artifacts: none
```

Focused hotspot query confirmed `buildDeterministicCleanedCoupon` was no
longer present. `DeterministicVerificationCleanupUseCase.clean` is now a
focused domain-policy hotspot instead of a worker hotspot.

### Remaining Risk

- `VisionMergeDecision.build` is still complex because it preserves the full
  existing merge contract. The next slice should split store/code/expiry
  decision helpers inside the same vision package after full regression tests.
- `processCouponFromBitmap` still owns barcode routing and OCR-first fallback.
  A full `ImageImportPipeline` should wait until URI/PDF/import persistence can
  be split without changing extraction behavior.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.util.CouponInputManagerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
```

## 2026-07-01 - AI Orch Parallel Completion Slice

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipModels.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipResolver.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldCandidateExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/details/DetailViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/details/CouponDetailScreen.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldCandidateExtractorTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipResolverTest.kt`

### Why

- Remaining AI Orch tasks required moving from coarse modularity splits to
  scalable contracts:
  - `VisionMergeDecision.build` still needed internal helper decisions.
  - `CouponOwnershipResult` needed ranked field candidates, not just groups.
  - Detail UI needed to consume real WorkManager queue state from
    `CouponVerificationScheduler`.

### What It Solves

- `VisionMergeDecision` now has focused helper decisions for OCR fallback
  safety, store/description, code, expiry, layout, review, run path,
  extraction source, and trust JSON.
- `CouponOwnershipResult` now carries `fieldCandidates`, with
  `CouponFieldCandidate` entries for store, code, expiry, and description.
- `CouponFieldCandidateExtractor` produces ranked candidates from owned OCR
  groups with source group id, support spans, support count, ambiguity,
  rejection reason, and exact-code evidence.
- `CouponOwnershipResolver` now attaches candidate metadata to ownership
  results, creating the integration hook for future OCR-first group-scoped
  exact-code and expiry extraction.
- Detail screen now observes `CouponVerificationScheduler` queue state and
  surfaces live queued/running/blocked verification state instead of relying
  only on persisted cleanup status freshness.

### How Good It Is

Good scalable contract slice. It does not yet change capture/save behavior for
exact-code and expiry groups; it creates the candidate metadata needed to make
that next step safe and testable.

### Remaining Risk

- `OcrFirstCouponExtractor` still needs to consume the full ownership candidate
  contract beyond the no-code fast path.
- `UniversalExtractionService` is still a mechanical split candidate.
- Repository `FieldTrustMergePolicy` should wait until candidate metadata is
  propagated through the capture/merge boundary.
- Detail queue-state UI is wired on the detail screen; home/list UI still relies
  on persisted coupon status.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.CouponVerificationSchedulerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.ownership.CouponFieldCandidateExtractorTest --tests com.example.coupontracker.extraction.ownership.CouponOwnershipResolverTest --tests com.example.coupontracker.extraction.ownership.CouponOwnershipGrouperTest
```

## 2026-07-01 - Home Queue-State Visibility Slice

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/ui/home/HomeViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/home/HomeScreen.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/model/CouponUiMapper.kt`
- `app/src/main/kotlin/com/example/coupontracker/universal/UniversalExtractionService.kt`
- `app/src/main/kotlin/com/example/coupontracker/universal/UniversalCandidateBlender.kt`
- `app/src/main/kotlin/com/example/coupontracker/universal/UniversalCouponFactory.kt`
- `app/src/main/kotlin/com/example/coupontracker/universal/UniversalExtractionTextHeuristics.kt`

### Why

Detail screen could already show live WorkManager verification state, but the
home wallet still depended only on persisted cleanup status. That left the
main list looking stale while Gemma verification was queued/running.

### What It Solves

- `HomeViewModel` now observes `CouponVerificationScheduler` queue state for
  currently visible coupon ids and removes obsolete observers when filters
  change or the ViewModel is cleared.
- `HomeUiState` carries per-coupon `CouponVerificationQueueState`.
- `HomeScreen` passes the live queue state into `Coupon.toCouponCardModel`.
- `CouponUiMapper` treats queued/running/blocked WorkManager state as fresher
  than persisted cleanup status for wallet status labels and progress.
- `UniversalExtractionService` is split mechanically so candidate blending,
  coupon construction, and shared OCR text heuristics live in focused internal
  collaborators instead of one monolithic service body.

### How Good It Is

Good UI-state scalability slice. WorkManager ownership remains centralized in
`CouponVerificationScheduler`; home UI does not duplicate enqueue/dedupe logic.
The universal extraction split is a behavior-preserving modularity slice; it
reduces service ownership breadth without changing the external service
contract.

### Remaining Risk

- The home queue-state work is a visible-state improvement only. It does not
  change extraction, merge, or save behavior.
- Broader home/list tests can be added once the Compose wallet state contract
  is stabilized.
- The universal extraction split still needs a focused hotspot refresh to
  quantify the complexity drop after the full tree settles.
- Two parallel worker agents for OCR candidate consumption and universal
  extraction splitting were closed because they did not return a final result
  within bounded waits; the landed universal files were reviewed locally and
  validated by full unit/build checks before being treated as integrated.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:compileDebugKotlin
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

## 2026-07-01 - OCR Review Gate And Runtime Health Ownership

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestrator.kt`
- `app/src/main/kotlin/com/example/coupontracker/ocr/TesseractHealthGate.kt`
- `app/src/main/kotlin/com/example/coupontracker/ocr/TesseractOcrEngine.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/GemmaFieldLabelRunner.kt`
- `app/src/test/java/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestratorTest.kt`
- `app/src/test/java/com/example/coupontracker/ocr/TesseractHealthGateTest.kt`

### Why

Phone evidence showed that Gemma rejection happened after rows had already
been saved. The first-save boundary only rejected `success=false` OCR
extractions, but `OcrFirstCouponExtractor.finalizeCoupon` can mark a parsed
coupon as `needsAttention=true` while still returning `success=true`. That
allowed weak full-image OCR candidates to be saved as real coupon fields.

Logs also showed repeated Tesseract init failures and long runtime stalls.
Those failures were not the primary data-quality root cause, but retrying a
known-bad native OCR engine in every path adds avoidable latency and noise.

### What It Solves

- Full-image OCR results now route to guarded review fallback when either
  `success=false` or the coupon itself is `needsAttention=true`.
- A `success=true` but review-required Airtel-like OCR parse no longer direct
  saves mixed foreground/background fields.
- Tesseract initialization is protected by a process-level health gate. After
  a proven init failure, future calls skip native init attempts and let ML Kit
  remain the working OCR path.
- Gemma field-label timeouts now come from `VisionRuntimePolicy`, not direct
  `VisionVerificationConfig` coupling inside `GemmaFieldLabelRunner`.

### How Good It Is

Good scalable boundary fix. It moves trust ownership to the save gate and
runtime health ownership to a reusable OCR policy object instead of adding
one-off checks inside coupon parsing or merge code.

### Remaining Risk

- Existing already-saved bad rows still need device/database cleanup or manual
  review; this change protects new scans.
- Foreground modal ownership still depends on OCR ownership groups and VLM
  layout/crop proof. More screenshot regression fixtures are needed for
  Airtel-style modal-over-grid cases.
- Tesseract remains available after a successful init; this only disables it
  after process-level init failure.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.ocr.TesseractHealthGateTest --tests com.example.coupontracker.ui.viewmodel.ScannerPostExtractionOrchestratorTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
```

## 2026-07-01 - Owned Exact-Code And Expiry Candidate Boundary

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractor.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractorTest.kt`

### Why

The scalable ownership architecture needs exact-code and expiry extraction to
come from the same proven card/modal group. A broad vertical OCR window around
a code can still capture expiry text from a previous or nearby card, which is
the class of failure seen in IKEA/Uber-style mixed voucher screenshots.

### What It Solves

- OCR-first exact-code groups now select a compact owned group around the code:
  preceding store/offer text stops at previous action, chrome, previous code,
  or previous expiry; following text stops at the next code/chrome, after the
  local post-code window, or after the local action boundary.
- Expiry date parsing for owned exact-code capture now consumes the owned expiry
  candidate text directly, so the saved expiry value and expiry ownership proof
  come from the same group.
- Regression coverage proves an expiry inside the owned group is attached, while
  an expiry from the previous visible card is not attached to the active code
  coupon.

### How Good It Is

Good scalable candidate-boundary slice. It avoids store-specific rules and
keeps field ownership in the OCR candidate layer before save/verification. It
also complements the save-gate fix: unsafe or review-required full-image OCR
still cannot direct-save as verified truth.

### Remaining Risk

- Some valid layouts may place expiry above the code. Those should be handled
  only when a stronger card/modal boundary proves the whole group, not by a
  broad vertical code window.
- Device replay is still required for the live IKEA/Uber and Airtel screenshots.
- Absolute expiry parser coverage remains limited to the existing
  `ExpiryDateExtractor` contract; this slice intentionally used the live
  `Expires in N days` wording in tests.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.capture.OcrFirstCouponExtractorTest --tests com.example.coupontracker.extraction.ownership.CouponFieldCandidateExtractorTest
```

## 2026-07-02 - Verification Replacement And Layout Runtime Timeout

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/CouponVerificationScheduler.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/test/java/com/example/coupontracker/worker/CouponVerificationSchedulerTest.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`

### Why

Review found two scalable runtime regressions:

- User-requested verification cancelled old coupon-tagged work and immediately
  appended replacement work to the global unique chain. Since WorkManager
  cancellation is asynchronous, the replacement could become dependent on the
  still-live old leaf and then be cancelled or blocked with it.
- Gemma layout runtime preparation was outside the layout timeout, so a hung
  model acquisition/session setup could stall `VerifyCouponWorker` before OCR
  fallback or failed-review handling.

### What It Solves

- Manual verification now awaits the WorkManager cancel `Operation` before
  appending the replacement request.
- The scheduler wait is covered by a focused fake `Operation` unit test.
- `VisionCropPreparer` now wraps layout runtime preparation and layout
  extraction in the same layout detector timeout.
- Layout timeout classification now treats `TimeoutCancellationException` as
  `layout_timeout`, so the worker records the correct fallback reason.
- A hung layout runtime prepare now falls back to OCR-targeted crop instead of
  hanging the worker.

### How Good It Is

Good concurrency and runtime-boundary fix. It does not change coupon extraction
semantics; it makes the existing replacement and fallback contracts reliable
under asynchronous WorkManager cancellation and slow model startup.

### Remaining Risk

- WorkManager replacement behavior still uses one global queue for Gemma
  verification. That preserves global backpressure, but future work can add a
  small integration test with real WorkManager if needed.
- The layout timeout is still a fixed policy value by default; the constructor
  override exists only so tests can prove timeout behavior quickly.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.CouponVerificationSchedulerTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
```

## 2026-07-02 - Lazy Trust Repair For Existing Bad Rows

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/data/model/FieldTrustSnapshot.kt`
- `app/src/main/kotlin/com/example/coupontracker/data/repository/CouponRepositoryImpl.kt`
- `app/src/test/java/com/example/coupontracker/data/repository/CouponRepositoryTest.kt`
- `docs/knowledge-base/roadmap.md`

### Why

Earlier OCR/upload rows could be persisted with `fieldTrustJson` marked as
`USER_CONFIRMED` even though the user never edited or confirmed the fields.
New save paths now avoid that, but existing rows would still look stronger than
their evidence unless the app repaired them on read or re-save.

### What It Solves

- Repository read paths now normalize field trust before returning coupons to UI
  or callers.
- Non-user extraction rows with stale `USER_CONFIRMED` trust are downgraded to
  reviewable OCR guesses/unknowns based on their actual field values.
- Those repaired rows are marked `needsAttention=true`; cleaned rows are
  downgraded to failed review with `Field trust needs review`.
- Explicit `USER_EDITED` rows keep `USER_CONFIRMED`.
- Roadmap pending items were updated so already-implemented ownership,
  exact-code evidence, queue-state wiring, and trust-repair work are no longer
  listed as completely pending.

### How Good It Is

Good lazy repair. It avoids a destructive one-shot DB rewrite while ensuring
old bad rows do not continue to appear user-confirmed when loaded through the
repository. It also keeps user-confirmed manual edits intact.

### Remaining Risk

- This repair is lazy; direct DAO/debug database reads still show raw stored
  rows until they are updated through repository flows.
- Review UI still needs richer candidate display/copy rules for guessed versus
  verified fields.
- Live device replay is still required for Airtel/IKEA/Lenskart screenshots.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.data.repository.CouponRepositoryTest --tests com.example.coupontracker.data.model.FieldTrustSnapshotTest
```

## 2026-07-02 - Customer-Safe Extraction Wording

### Files Changed

- `app/src/main/res/values/strings.xml`
- `app/src/main/kotlin/com/example/coupontracker/data/util/DescriptionUtils.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/MissingFieldPolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/details/CouponDetailScreen.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/components/CouponItem.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/model/CouponUiMapper.kt`

### Why

The trust flow correctly marks weak extraction output as not confirmed, but the
UI exposed raw pipeline wording such as scan uncertainty labels and review
failure phrases. That made the product feel broken even when the underlying
safety rule was working.

### What It Solves

- User-facing card/detail/status copy now uses product-safe wording such as
  `Check details`, `Scanned from image`, and `Offer details unavailable`.
- Store names are no longer prefixed with uncertainty labels in card/detail
  surfaces.
- Cleanup errors shown in the detail status card are mapped to customer-safe
  messages, including legacy saved rows.
- Default saved fallback descriptions no longer use raw review wording.
- Tests now assert the new wording contract.

### How Good It Is

Good UI/content boundary fix. It keeps the field-trust and attention flags in
place, so unsafe extraction still cannot become an actionable verified coupon
just because the copy is cleaner.

### Remaining Risk

- Existing database rows may still store old fallback strings, but detail UI
  maps old cleanup errors and description formatting filters old placeholders.
- More copy polish can be done later across debug-only panels, but the reported
  customer-visible words were removed from Android app source.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

All three checks passed.

## 2026-07-03 - Code Extraction Strategy Candidate Contract

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponCodeExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipModels.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldCandidateExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/OwnedCouponFieldExtractor.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/rules/CouponCodeExtractorTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldCandidateExtractorTest.kt`

### Why

The next hardcoding hotspot was coupon-code regex authority. `CouponCodeExtractor`
returned a raw string, so callers could not tell whether a code came from an
explicit label, a standalone mixed token, a foreground modal alpha token, or a
nearby fallback. That made regex output look like final truth instead of a
candidate with provenance.

### What It Solves

- `CouponCodeExtractor.extract(...)` remains backward compatible.
- New `extractCandidate(...)` returns `CouponCodeCandidate` with strategy id,
  confidence, trust, and evidence kind.
- Code regex paths are split into named `CouponCodeStrategy` implementations:
  split code line, code line, inline labeled code, inline code word,
  standalone alphanumeric, foreground modal alpha, and context line code.
- `CouponFieldCandidate` now carries optional strategy/trust/evidence metadata.
- Owned field extraction uses the candidate path while preserving existing
  string-return behavior for older callers.
- Mixed owned groups now keep code candidates scoped to their source group, so
  a background code does not become global OCR truth.

### How Good It Is

Good first strategy migration. It does not remove regexes, but it converts the
highest-risk code regexes from hidden truth-makers into named candidate
strategies with provenance. This prepares the same pattern for store,
description, and expiry strategy migration.

### Remaining Risk

- Most non-code regex utilities still return direct values and need the same
  candidate strategy treatment.
- Existing callers of `CouponCodeExtractor.extract(...)` still receive a plain
  string for compatibility, so save eligibility must continue to require
  ownership proof before trusting those values.
- Strategy confidence values are currently deterministic defaults; they are
  centralized by strategy id but not yet learned or remotely tunable.

### Tests/Evidence

Focused checks passed:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.rules.CouponCodeExtractorTest --tests com.example.coupontracker.extraction.ownership.CouponFieldCandidateExtractorTest --tests com.example.coupontracker.extraction.capture.OcrFirstCouponExtractorTest
```

## 2026-07-04 - Prompt Bounds Bias Removal And Owned Field Strategies

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/VisionVerificationPrompts.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/layout/VlmCouponLayoutDetector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/OwnedFieldCandidateStrategies.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldCandidateExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/OwnedCouponFieldExtractor.kt`
- `app/src/test/kotlin/com/example/coupontracker/worker/VisionVerificationPromptsTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldCandidateExtractorTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/OwnedCouponFieldExtractorTest.kt`

### Why

Gemma layout prompts included a concrete normalized bounds example. Recent
failures showed Gemma could return layout responses with bad or copied-looking
bounds, so the prompt should preserve the schema contract without giving the
model fake coordinates to imitate. At the same time, store, description, and
expiry extraction still had inline heuristics in the owned OCR path, leaving
parallel field-authority logic outside the candidate strategy contract.

### What It Solves

- Layout prompts now ask for measured `x,y,w,h` bounds and explicitly say not to
  copy example values.
- Fake normalized example bounds were removed from both Gemma verification
  prompts and the VLM layout detector prompt.
- Store, description, and expiry owned extraction now run through named
  `OwnedFieldCandidateStrategy` implementations.
- `OwnedCouponFieldExtractor` consumes shared candidates instead of duplicating
  store/description/expiry heuristics.
- Tests now block reintroducing fake prompt bounds and assert strategy metadata
  for store, description, expiry, no-code, and exact-code candidates.

### How Good It Is

Good root-cause slice. It removes one direct model-output bias and moves all
owned field extraction toward a single candidate/provenance contract. It does
not make Gemma perfect, but it removes an avoidable prompt anchor that could
encourage bad normalized bounds.

### Remaining Risk

- Legacy full-text extraction utilities still contain regex-heavy direct value
  extraction outside the owned candidate strategy path.
- Prompt wording can reduce copied-bounds risk, but runtime validation must
  continue rejecting low-confidence or unusable bounds.
- Description and expiry strategies are still deterministic heuristics; they
  now have strategy identity/provenance, but their scoring is not learned.

### Tests/Evidence

Focused checks passed:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.ownership.CouponFieldCandidateExtractorTest --tests com.example.coupontracker.extraction.ownership.OwnedCouponFieldExtractorTest --tests com.example.coupontracker.worker.VisionVerificationPromptsTest --tests com.example.coupontracker.extraction.capture.OcrFirstCouponExtractorTest
```

Static prompt search confirmed no production prompt contains the removed fake
layout bounds strings. Parser tests still contain synthetic bounds fixtures,
which is expected.

## 2026-07-02 - Capture Ownership Gate And Gemma State Contract

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CaptureOwnershipGate.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/ExtractCouponUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/util/CouponInputManager.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/CropOcrValueResolver.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionFieldLabelReader.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionVerificationPrompts.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParser.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`

### Why

Recent IXIGO and UNI GOLDX uploads showed the same root architecture issue:
mixed full-screen OCR could become saved coupon fields before foreground
modal/card ownership was proven. Gemma then ran later against polluted evidence
or low-confidence fallback crops and correctly refused to verify.

### What It Solves

- Full-screen OCR-owned groups now need foreground/modal proof before they can
  produce saved fields.
- Scoped crop OCR is explicitly marked as `SCOPED_CROP`, preserving crop-first
  extraction while blocking mixed full-screen shortcuts.
- `CouponInputManager` now applies a capture ownership gate to demoted
  single-screenshot inputs with mixed coupon/no-code/code/offer signals.
- Gemma field-label prompts now ask for layout/state/visibility only, not exact
  store, offer, code, or expiry text.
- `CropOcrValueResolver` derives exact code/store/offer/expiry candidates from
  crop OCR after Gemma states are parsed.
- No-code verification no longer accepts Gemma evidence text alone; crop OCR
  must contain no-code evidence or the fallback boundary must already be proven.

### How Good It Is

Good scalable boundary fix. It moves ownership enforcement before save and
narrows Gemma to the role it can perform reliably: foreground state/layout
verification on a crop. OCR remains final authority for exact visible text.

### Remaining Risk

- This does not make Gemma inherently faster or guarantee high-confidence
  layout JSON on every screenshot.
- If no foreground crop/ownership proof exists, the app will now prefer a safe
  check item over saving mixed fields.
- Live phone replay is still required to confirm IXIGO and UNI GOLDX behavior
  against real ML Kit OCR block geometry.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

Both checks passed.

## 2026-08-06 - Versioned Per-Entity Verification Work Identity

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/ProcessingWorkIdentity.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/CouponVerificationScheduler.kt`
- Candidate pipeline, layout, and verification enqueue call sites
- `app/src/test/java/com/example/coupontracker/worker/CouponVerificationSchedulerTest.kt`

### Why

Legacy coupon verification first queried work by tag and then appended to one
global unique-work chain. The query and enqueue were not atomic, so independent
save/form callers could both observe no live work and append duplicate Gemma
verification for the same coupon. User-requested verification also cancelled by
tag before appending, which left another cancellation/enqueue race.

Candidate work names were scoped to session/candidate IDs but omitted the
pipeline version, allowing work from an older implementation to suppress a new
version after an app upgrade.

### What It Solves

- Automatic verification uses one coupon-and-version unique name with
  `ExistingWorkPolicy.KEEP`; duplicate callers converge atomically inside
  WorkManager.
- User-requested verification uses the same identity with `KEEP`, so it cannot
  cancel or overlap live automatic work. Once that work is terminal, the same
  policy permits a new explicit verification request.
- Queue observation reads the same unique-work identity used for scheduling.
- Candidate intake, layout, layout retry, and candidate verification names now
  include the persisted pipeline version.
- Work-name components are validated instead of accepting unbounded path-like
  strings.

### How Good It Is

This is an architectural concurrency fix rather than caller-specific
debouncing. Correctness no longer depends on how many UI/use-case paths request
verification or on a process-local preflight query.

### Remaining Risk

- Per-coupon identities no longer serialize different coupons through the old
  global append chain. A separate process-wide model-runtime lease is still
  required before enabling parallel expensive VLM verification broadly.
- Work already persisted under the retired global queue name may finish once
  after an app upgrade; new requests cannot add more work to that queue.
- A user request made while automatic verification is live joins the existing
  work rather than upgrading its input mode. The UI exposes the live state, so
  an explicit vision retry can be requested after that work becomes terminal.

### Tests/Evidence

Focused tests cover automatic `KEEP`, user-requested `KEEP`, version
separation for every candidate stage, and rejection of unsafe work components.

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.CouponVerificationSchedulerTest
```

Focused checks passed.

## 2026-07-28 - Candidate-First Ownership and Commit Boundary

### Why

The previous image-to-`Coupon` paths could collapse a full screenshot before a
durable card/modal identity existed. Later verification could reject a mixed
update, but it could not undo an earlier cross-card save. Session/candidate
tables existed as a foundation but were not connected to proposal, crop,
evidence, or commit execution.

### What It Solves

- Schema 20 gives sessions typed source/hash/timestamp/stage/count state and
  candidates typed geometry, completeness, ownership, crop, rejection,
  idempotency, and linked-Coupon state.
- Candidate exact-field provenance is stored in
  `coupon_candidate_field_evidence`; diagnostic JSON cannot authorize commit.
- Intake work persists the original and SHA-256 before OCR/model execution.
- Fast contour/OCR/heuristic proposals are fused before conditional Gemma
  layout. Full-image sentinels and partial cards remain non-saveable exclusion
  zones.
- Selected candidates receive durable original-resolution crops with padding
  clamped at neighboring candidates.
- `CandidateVerificationWorker` reads the crop only, persists crop-scoped OCR
  evidence, applies the bundle gate, and calls a single transactional
  `CommitProcessingCandidateUseCase`.
- `OFF`, `SHADOW`, review-only, single, and multi rollout modes are typed;
  shadow candidates perform zero Coupon writes.
- Authoritative scanner, gallery/form upload, Smart Capture, batch,
  share-routed scanner/batch, and rendered PDF-page inputs return durable
  sessions without invoking the legacy writer.
- The main app exposes a reopenable processing-session inbox. Candidate cards
  show crops and typed evidence and support user edit/save, reject, and
  pre-commit layout retry.

### How Good It Is

This repairs the structural trust boundary rather than adding a merchant
exception. A Coupon commit now requires persisted candidate ownership,
accepted crop provenance, bundle validation, repository preservation, and an
idempotency key inside one Room transaction.

### Remaining Risk

- Legacy XML-only compatibility entry points still use the old Coupon-returning
  adapter; the active Compose scanner/upload/batch surfaces use the session
  handoff. The compatibility adapter fails closed if called in authoritative
  mode.
- Shadow sessions persist candidate bounds, evidence, decisions, and zero
  candidate Coupon writes, but a single typed record joining the asynchronous
  candidate result to the legacy result/latency is still pending.
- Bounded global OCR spans and crop OCR spans are persisted in separate typed
  tables; the review UI still needs to expose their provenance clearly.
- Real-device smoke evidence is still required for detector/VLM geometry,
  process restart, and WorkManager retry behavior.

### Tests/Evidence

- Java 17 debug Kotlin compilation passed after the schema, proposal, crop,
  provenance, worker, and commit slices.
- Candidate geometry, selection, padding, sentinel, shadow, relative-expiry,
  and auto-save policies have focused unit coverage.
- The focused coordinator, selection, universal-authority, and migration suite
  passes; architecture-dependent migration cases are skipped on arm64 hosts.
- Migration coverage includes version 17, 18, and 19 inputs to schema 20.

## 2026-07-26 - Verification Field Authority Boundary

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldAuthorityPolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VerifyCouponWorker.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldModels.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/RedeemCodeOwnershipGate.kt`
- `app/src/main/kotlin/com/example/coupontracker/data/repository/CouponRepositoryImpl.kt`

### Why

A Zepto voucher screenshot contained `CREDBASS` on a partially visible card and
`CAFE50` on the active Zepto Cafe card. Initial capture correctly created a
multi-coupon review record, but `VerifyCouponWorker` later ran deterministic
cleanup against the saved full-screen OCR. That rebuilt a cross-card bundle
before ownership was established. The subsequent vision merge reported
`MERGE_REJECTED` but could still write candidate fields, and direct repository
updates did not reapply the redeem-code ownership gate.

### What It Solves

- Multi-coupon review records can no longer run field-mutating deterministic
  cleanup against full-screen OCR, including later runs that already have an
  unrelated crop proof.
- Automatic verification still proceeds to layout/crop isolation when
  deterministic cleanup is intentionally blocked.
- Ambiguous, unproven, or full-image vision inputs cannot mutate store,
  description, code, expiry, or their states.
- Owned crops can update individually supported fields while unresolved fields
  remain review-only.
- Vision ownership proof is typed through the merge input and serialized into
  persisted evidence.
- Crop-size limits are evaluated on the owned bounds before padding, so a valid
  near-full-width coupon is not rejected merely because safety padding reaches
  the image edge.
- Direct insert/update/save-or-merge repository paths sanitize unsafe mixed-OCR
  redeem codes.

### How Good It Is

This changes the authority contract rather than adding brand- or code-specific
exceptions: full-screen OCR is candidate evidence, owned crop OCR is exact-text
evidence, and persistence remains gated. A rejected ownership boundary now
means no field mutation, not only a failed cleanup label.

### Remaining Risk

- Foreground recovery must still isolate enough of the active card to expose
  every desired field. A proven crop may correctly recover code and offer while
  leaving expiry unresolved for review.
- Device OCR and Gemma layout latency remain independent reliability issues.
- The live Zepto screenshot should be replayed after install to verify the
  actual device path produces `CAFE50` or leaves the code unset; it must never
  persist `CREDBASS` from the background card.

### Tests/Evidence

Focused unit coverage includes:

- `CouponFieldAuthorityPolicyTest`
- `VisionEvidenceMergePolicyTest`
- `VerifyCouponWorkerTest`
- `CouponRepositoryTest`
- `RedeemCodeOwnershipGateTest`

The focused suite passed with Java 17. Full unit, build, diff, and device replay
checks are recorded in the final handoff for this change.

## 2026-07-26 - Detector Evidence And Cancellation Boundaries

### Why

A review found that detected-crop metadata was shaped like an
`ownershipProof`, allowing batch OCR to bypass the mixed-code ownership gate.
The universal extraction path also caught coroutine cancellation and converted
it into a review-only extraction result.

### What Changed

- `DetectedCropCouponBuilder` now records `detectedRegion` provenance rather
  than an `ownershipProof`. A detector rectangle alone cannot establish that
  every extracted field belongs to the same coupon.
- `CouponSaveEligibilityPolicy` therefore continues to require a proof emitted
  by an ownership component before mixed OCR codes can bypass
  `RedeemCodeOwnershipGate`.
- `UniversalCandidatePassRunner` and `UniversalExtractionService` rethrow
  `CancellationException`; ordinary extraction failures still produce their
  existing fallback behavior.

### How Good It Is

This restores the authority contract without brand rules: detector geometry is
useful provenance, owned OCR or Gemma-backed layout proof is ownership, and
cancelled work is never repackaged as a coupon result.

### Remaining Risk

Detected-crop batch extraction still needs real-device screenshot replay. The
fix prevents false proof from bypassing the code gate, but cannot make an
incorrect detector crop contain the right coupon.

### Tests/Evidence

- `RedeemCodeOwnershipGateTest` covers mixed code text with detector-only
  evidence.
- `CouponSaveEligibilityPolicyTest` rejects detector-region metadata.
- `UniversalExtractionServiceTest` asserts progressive extraction cancellation
  propagates to its caller.

## 2026-07-04 - Universal Full-Text Extraction Is Review-Gated

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/universal/UniversalCouponFactory.kt`
- `app/src/test/kotlin/com/example/coupontracker/universal/UniversalCouponFactoryTest.kt`

### Why

The owned foreground pipeline now blocks mixed screenshot OCR, but the older
universal extraction factory could still build a clean-looking coupon directly
from blended full-screen text candidates. That was remaining save-boundary debt:
without an owned surface, high-confidence full-text candidates still should not
be treated as verified coupon truth.

### What It Solves

- Universal full-text extraction now saves as an explicit unowned candidate.
- Extracted store, offer, code, and expiry are preserved for review/evidence.
- `needsAttention`, `LOW_CONFIDENCE` layout, OCR source, and debug evidence are
  set consistently when ownership is not proven.
- `NO_CODE_NEEDED` becomes `codeState=NO_CODE_NEEDED` instead of a redeem code.
- The fallback visible description no longer uses generic review wording.

### How Good It Is

Good root-cause containment for the legacy path. It does not hardcode brands or
screenshots; it changes the authority contract so only owned/cropped extraction
can become clean primary truth. Universal extraction remains useful as evidence
and candidate generation.

### Remaining Risk

- The universal detector/blender still contains older heuristic logic. That is
  acceptable while this path is review-gated, but future modular cleanup should
  migrate those heuristics behind typed strategies like the owned-field path.
- Live device replay is still needed to prove exact UI wording and scheduling
  behavior after installation.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.universal.UniversalCouponFactoryTest
```

Focused check passed.

## 2026-07-04 - Post-90 Ownership, Prompt, Gemma, And Review Contract Pass

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/GemmaVisionPrompts.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionVerificationPrompts.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/layout/VlmCouponLayoutDetector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParser.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/VisualOwnershipDetector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/DetectedCropCouponBuilder.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/model/CouponEvidenceUiModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/universal/UniversalCandidatePassRunner.kt`
- `app/src/main/kotlin/com/example/coupontracker/universal/UniversalExtractionService.kt`
- `docs/knowledge-base/vlm-ocr-contract.md`
- `docs/knowledge-base/extraction-function-map.md`
- `docs/knowledge-base/ui-state-matrix.md`

### Why

After the 90+ modularity checkpoint, the remaining debt was propagation and
hardening: prompt duplication, detected-crop ownership not using the shared
proof contract, visual ownership detectors covering only bright neutral modals,
Gemma placeholder field-label output, review UI lacking typed candidate/proof
data, and `UniversalExtractionService` still owning too many candidate-pass
details.

### What It Solves

- Gemma layout/field-label/verification prompts now have one canonical source.
- Detected crop extraction emits typed `ownershipProof` evidence.
- Gemma compact/nested field-label parsing drops or rejects placeholder
  `store`/`offer`/`code`/`expiry` values.
- Visual ownership recovery supports bright, dark, and colored foreground
  surfaces plus lower bottom-sheet surfaces through the same `OwnershipProof`
  output.
- Review UI has a typed parser for ownership and field candidates from debug
  evidence, and multi-coupon preview cards show compact ownership/candidate
  evidence.
- Android smoke reporting now includes a regression manifest for the known
  BE10X, UNI, IXIGO, Airtel/IKEA, and Lenskart cases as pending targets until
  their image assets are checked in.
- Universal candidate-pass execution is split out of the extraction service.
- Contract docs now specify VLM/OCR authority, routing, and UI state rules.

### How Good It Is

Good scalable propagation pass. It strengthens shared contracts and avoids
brand-specific rules. The detector expansion is still geometry/color-class
based, so it improves coverage without claiming every modal style is solved.

### Remaining Risk

- Device replay still requires a connected phone and checked-in image assets
  for the pending regression targets.
- Review screens surface structured evidence; accepting a candidate directly
  into a field is still a future UX enhancement.
- Further detector variants may be needed for transparent sheets or highly
  irregular offer surfaces.

### Tests/Evidence

Focused checks passed for prompt/layout, detected crop ownership, visual
ownership, Gemma parser, UI evidence parsing, and universal extraction.

## 2026-07-03 - Ownership Threshold Config Centralization

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/OwnershipGeometryConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/OwnershipTrustPolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/OcrFallbackBoundaryConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionCropConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrOwnedGroupExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipGrouper.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/VisualOwnershipDetector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/OwnedCouponFieldExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponFieldCandidateExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/OcrTargetedFallbackBoundaryPolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionVerificationConfig.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractorTest.kt`

### Why

Static hardcoding audit showed the main production debt was not brand-specific
patches; it was duplicated ownership, geometry, crop, and fallback thresholds
spread across OCR ownership, visual foreground detection, Gemma crop prep, and
merge safety. The repeated `0.5/0.65` confidence gates, modal foreground bands,
row buckets, crop windows, and fallback-boundary regexes made future fixes easy
to tune in one path while silently drifting in another.

### What It Solves

- Ownership confidence gates now live in `CouponOwnershipConfig`.
- OCR/visual ownership geometry now lives in `OwnershipGeometryConfig`.
- Trust checks for proven ownership and foreground modal proof now go through
  `OwnershipTrustPolicy`.
- OCR-targeted fallback boundary constants now live in
  `OcrFallbackBoundaryConfig`.
- Vision crop constants now live in `VisionCropConfig`, while
  `VisionVerificationConfig` remains the compatibility facade for callers.
- Owned OCR no-code candidate extraction now stores no-code as
  `codeState=NO_CODE_NEEDED` with `redeemCode=null`, not as a fake literal
  coupon code.

### How Good It Is

Good behavior-preserving architecture slice. It does not make the heuristics
learned or perfect, but it gives the thresholds one owner and keeps the
authority split clearer: ownership proves scope, OCR candidates provide exact
text, and no-code is a state rather than a redeem-code value.

### Remaining Risk

- Regex-heavy field extraction utilities still need the next strategy migration
  pass so regexes produce candidates with provenance instead of acting as hidden
  field authorities.
- Existing geometry values are still hand-tuned; this change centralizes them
  without recalibrating them.
- More fixture coverage is still needed for IXIGO exact-code modal, UNI GOLDX
  no-code modal, BE 10X/MakeMyTrip background, and IKEA/Uber expiry conflicts.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

All three checks passed.

## 2026-07-02 - AI Orch 90+ Modularity Push

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/util/CouponInputManager.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CouponBitmapPreflightProcessor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CouponBarcodeProcessor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CouponUrlProcessor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CouponUriInputProcessor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CouponIntentInputReader.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerScanCoordinator.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerPreviewCoordinator.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerCouponSelectionCoordinator.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerFeedbackCoordinator.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionOcrTargetedCropPreparer.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrFirstCouponExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/OcrOwnedGroupExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/MultiCouponExtractionService.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/MultiCouponProgressiveFallbackExtractor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/MultiCouponDeduper.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/CouponRegionCropper.kt`
- `docs/knowledge-base/modularity-scorecard.md`

### Why

The previous modularity pass improved ownership contracts but left several
large orchestration classes above the auditability threshold. That made the
Gemma/ownership pipeline harder to reason about and kept save, scan, fallback,
and UI action responsibilities tangled.

### What It Solves

- `CouponInputManager`, `ScannerViewModel`, `VisionCropPreparer`,
  `OcrFirstCouponExtractor`, and `MultiCouponExtractionService` are now below
  the roughly 500-line orchestration threshold.
- Gemma layout preparation, foreground recovery, OCR-targeted fallback crop
  preparation, and merge trust policy are separate modules.
- Scanner scan routing, preview persistence, feedback, and coupon selection are
  separate coordinators.
- Owned OCR foreground extraction is isolated in `OcrOwnedGroupExtractor`.
- Multi-coupon region cropping, dedupe, and progressive fallback are isolated.
- No-code verification now stores the state, not the literal phrase, as coupon
  truth.

### How Good It Is

This reaches the current architecture scorecard target of 90/100. It is a
scalable modularity step because the main classes now express pipeline
orchestration while proof, crop, fallback, persistence, feedback, and merge
authority live in smaller modules.

### Remaining Risk

- `UniversalExtractionService` is still borderline and should be split later.
- Review UI still needs structured proof/candidate consumption.
- Live-device fixtures are still required for BE10X, UNI, IXIGO, Airtel/IKEA,
  and Lenskart modal/background screenshots.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:cleanTestDebugUnitTest :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.ui.viewmodel.ScannerMultiCouponBatchCoordinatorTest --tests com.example.coupontracker.extraction.ownership.CouponSaveEligibilityPolicyTest --tests com.example.coupontracker.extraction.ownership.VisualOwnershipDetectorTest
```

Focused checks passed after cleaning stale Gradle test binary output.

## 2026-07-03 - Low Confidence Gemma No-Code State Verification

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParser.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionOcrMergePolicy.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParserTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

Logcat for coupon 28 showed Gemma returned compact field labels with
`ls=MODAL_FOREGROUND`, `cs=NO_CODE_NEEDED`, and `cv=true`, but because
`conf=LOW_CONFIDENCE`, the parser downgraded the code state to `UNKNOWN`.
Merge then rejected the coupon even though the owned crop OCR contained
`NO CODE NEEDED`.

### What It Solves

- Low-confidence compact labels preserve `NO_CODE_NEEDED` only as a candidate
  state when the code field is visible.
- Merge accepts that low-confidence state only when owned crop OCR proves the
  no-code phrase and other fields are crop-supported.
- No-code is no longer persisted as the literal redeem code in either merge
  path; it is represented as `redeemCode = null` plus
  `codeState = NO_CODE_NEEDED`.
- Owned crop OCR without an expiry signal can verify `expiryState=NOT_VISIBLE`
  for foreground modal cases.
- Split-line crop OCR can support descriptions through token evidence, which
  covers cases like `Zero / Forex / Card`.

### How Good It Is

Good scalable fix. It does not trust low-confidence Gemma text directly; it
lets Gemma provide a state hint, then requires owned-crop OCR evidence before
verification can pass.

### Remaining Risk

- This fixes the merge/parser failure shown in the log. It does not replay the
  physical device screenshot by itself.
- Existing rows saved before this fix still need review or cleanup.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.vision.VisionFieldJsonParserTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
```

Focused parser and merge-policy checks passed.

## 2026-07-02 - Scanner Multi-Coupon Batch Coordinator

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerMultiCouponBatchCoordinator.kt`
- `app/src/test/kotlin/com/example/coupontracker/ui/viewmodel/ScannerMultiCouponBatchCoordinatorTest.kt`

### Why

`ScannerViewModel` still owned multi-coupon manual adjustment, crop OCR,
coupon building, persistence, analytics, per-coupon error handling, and crop
release in one batch method. That made the scanner surface harder to reason
about while ownership and extraction routing are being modularized.

### What It Solves

- Moves multi-coupon batch processing into a dedicated UI-layer coordinator.
- Keeps `ScannerViewModel` responsible for launching scan actions and setting
  top-level UI state.
- Preserves selected-only versus process-all manual override behavior.
- Preserves per-coupon error continuation, analytics events, and instance
  release after each attempted crop.

### How Good It Is

Good behavior-preserving modularity slice. It removes a cohesive batch
responsibility from the ViewModel without touching extraction, ownership,
Gemma, or domain use cases.

### Remaining Risk

- `ScannerViewModel` is still large and should be split further by scan routing,
  preview save, and feedback learning.
- Manual override writes are still not exposed outside tests; this change only
  preserves the existing internal selection behavior.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.ui.viewmodel.ScannerMultiCouponBatchCoordinatorTest
```

Focused check passed.

## 2026-07-02 - Coupon Bitmap Preflight Processor

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/util/CouponInputManager.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CouponBitmapPreflightProcessor.kt`

### Why

`CouponInputManager.processCouponFromBitmap(...)` still owned quick OCR,
classification, multi-coupon routing, capture ownership gating, Gemma pre-save
ownership extraction, and OCR-owned foreground fallback before it reached
barcode and standard OCR extraction. That made the bitmap capture save boundary
harder to reason about and harder to reuse.

### What It Solves

- Extracts bitmap preflight into `CouponBitmapPreflightProcessor`.
- Keeps `CouponInputManager` responsible for input orchestration, barcode
  routing, and final OCR fallback.
- Keeps multi-coupon blocking before full-image OCR.
- Keeps Gemma-owned foreground extraction before OCR-owned foreground fallback.
- Keeps unsafe mixed full-screen OCR returning a safe review coupon.

### How Good It Is

Good modularity slice with behavior preserved. It reduces one major
`CouponInputManager` responsibility without changing the crop-first or
Gemma/OCR authority split.

### Remaining Risk

- `CouponInputManager` is still large and still owns URI/PDF/URL/barcode flows.
- The new preflight collaborator can be tested more directly once fake OCR and
  classifier dependencies are injectable.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
```

Focused unit test suite passed.

## 2026-07-02 - Gemma Layout Geometry Recovery

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`

### Why

Live device evidence showed Gemma correctly identifying a foreground modal
context but returning unusable layout bounds (`confidence=0` or zero-size
coordinates). The previous pipeline treated that as total ownership failure and
fell back to review-only even when the foreground coupon card was visually
obvious.

### What It Solves

- `VisionCropPreparer` now keeps Gemma as the structure/ownership oracle, but
  when Gemma's raw layout response indicates foreground/modal ownership and its
  coordinates are unusable, it tries a reusable visual geometry recovery path.
- The recovery path finds a dominant bright foreground surface, validates size,
  centeredness, normalized bounds, and OCR text containment, then returns a
  normal `source=layout` crop.
- The fallback is not brand-specific and does not trust OCR fields directly; it
  only recovers the owned crop boundary so crop OCR can extract exact text.

### How Good It Is

Good scalable quality fix for modal screenshots. It addresses the root problem:
Gemma may be right about ownership state while wrong about coordinates. The app
can now recover coordinates from image geometry without loosening the
save-boundary trust rules.

### Remaining Risk

- It currently targets bright foreground coupon surfaces over dimmed
  backgrounds. Non-bright modal styles may still route to review-only.
- The detector intentionally requires contained OCR spans, so image-only coupon
  cards without readable text will not be auto-promoted.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest
```

Focused checks passed.

## 2026-07-02 - No-Code State Evidence Reconstructs Split OCR

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/rules/CouponTextBlocks.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/CropOcrValueResolver.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionVerificationConfig.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/DeterministicVerificationCleanupUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/util/CouponPostProcessor.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/deterministic/DeterministicCouponExtractor.kt`
- `app/src/test/java/com/example/coupontracker/worker/VerifyCouponWorkerTest.kt`
- `app/src/test/java/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicyTest.kt`

### Why

Live logcat for coupon `27` showed the ownership crop was fixed (`source=layout`
after geometry recovery), and Gemma correctly returned `cs=NO_CODE_NEEDED`.
The app still downgraded that state to `UNKNOWN` because crop OCR fragmented the
phrase across lines (`NO`, `CODE`, `NEEDED`) and contained OCR damage such as
`DDE NEEDED`.

### What It Solves

- `CouponTextBlocks.hasNoCodeEvidence(...)` now reconstructs no-code state
  evidence across nearby OCR tokens and accepts minor code-token damage only
  when neighboring `no` and `needed|required` support exists.
- Exact coupon code validation remains strict and still requires exact OCR
  phrase support.
- `CropOcrValueResolver` preserves Gemma `NO_CODE_NEEDED` when the owned crop
  OCR supports the state through reconstructed evidence.
- `VisionMergeDecision` only accepts no-code state verification from a trusted
  owned crop: Gemma layout crop or proven OCR-targeted boundary. Unproven OCR
  fallback remains review-only.
- Layout timeout budget is temporarily raised centrally from 60s to 120s, with
  the detector wrapper using the same central response timeout plus grace.

### How Good It Is

Good root-cause fix for the post-ownership failure. It separates exact-code
truth from visual/state truth: exact codes stay strict, while no-code state can
use high-confidence Gemma visibility plus reconstructed OCR state evidence
inside an owned crop.

### Remaining Risk

- The 120s layout budget is diagnostic/stabilization, not the final production
  cap. Device latency distribution should decide the final value.
- OCR damage support is intentionally narrow. More state phrases should be added
  through the same shared helper only with evidence.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.VerifyCouponWorkerTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest --tests com.example.coupontracker.extraction.model.GemmaVisionCouponModelTest
```

Focused checks passed.

## 2026-07-02 - Full-Screen OCR Requires Ownership Proof Before Save

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CaptureOwnershipGate.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestrator.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParser.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/capture/CaptureOwnershipGateTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParserTest.kt`
- `app/src/test/java/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestratorTest.kt`

### Why

The BE10X phone upload proved the root save-boundary bug: full-screen OCR could
still persist background-owned fields such as `MAKEMYTRIP` before Gemma layout
or field-label verification had a proven foreground coupon boundary. Gemma later
correctly stayed review-only because the OCR-targeted fallback crop was
ambiguous, but the bad primary fields were already saved.

### What It Solves

- Mixed modal/no-code screenshots with repeated `NO CODE NEEDED`, offer, and
  action rows now trip the capture ownership gate before broad full-image OCR.
- `ScannerPostExtractionOrchestrator` treats `FullImageOcr` as provisional:
  successful OCR cannot be persisted as clean truth unless the result carries
  owned OCR evidence (`owned_ocr_*` run path or owned extraction evidence).
- Compact Gemma field labels now parse boolean expiry state tokens, so responses
  such as `es:true` survive as `PRESENT` instead of collapsing to `UNKNOWN`.
- Tests cover the BE10X-shaped mixed modal gate, parser handling for
  `NO_CODE_NEEDED`, and the direct-save block for provisional full-image OCR.

### How Good It Is

Good root-cause boundary fix. It does not hardcode BE10X, MakeMyTrip, or any
particular screenshot coordinates. The rule is architectural: full-screen OCR is
allowed to produce review evidence, but clean primary fields need an owned
foreground/crop proof first.

### Remaining Risk

- A clean single coupon without crop ownership now routes through review rather
  than direct save in the `FullImageOcr` fallback path. That is intentional until
  Gemma/geometry proves the active surface before persistence.
- The next quality improvement is a stronger Gemma layout/modal cropper that can
  prove the foreground card bounds instead of relying on broad OCR-targeted
  fallback crops.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.capture.CaptureOwnershipGateTest --tests com.example.coupontracker.extraction.vision.VisionFieldJsonParserTest --tests com.example.coupontracker.ui.viewmodel.ScannerPostExtractionOrchestratorTest
```

Focused checks passed.

## 2026-07-02 - Gemma-Owned Crop Before Clean Persistence

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/PreSaveVisualOwnershipUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/SingleScanLayoutFallbackRouter.kt`
- `app/src/main/kotlin/com/example/coupontracker/util/CouponInputManager.kt`
- `app/src/main/kotlin/com/example/coupontracker/di/AppModule.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerPostExtractionOrchestrator.kt`
- `app/src/test/java/com/example/coupontracker/domain/usecase/ExtractCouponUseCaseSingleScanRouteTest.kt`
- `app/src/test/java/com/example/coupontracker/domain/usecase/CouponUseCaseBoundaryTest.kt`

### Why

The first save-boundary fix prevented mixed full-screen OCR from becoming clean
truth, but it did not complete the desired architecture: Gemma should own visual
structure before clean persistence. The app needed a pre-save path where Gemma
proves the active foreground/card bounds, OCR reads only that crop, and only then
can the coupon be saved as a normal extracted coupon.

### What It Solves

- `PreSaveVisualOwnershipUseCase` reuses the same two-pass Gemma layout cropper
  used by verification, but accepts clean pre-save extraction only when the crop
  source is Gemma layout (`source=layout`).
- OCR-targeted fallback and OCR geometry remain review evidence only for
  pre-save trust; they do not create primary truth.
- `CouponInputManager` tries Gemma-owned foreground extraction before returning
  the review-only coupon for mixed/modal screenshots.
- `SingleScanLayoutFallbackRouter` tries Gemma-owned crop extraction before any
  guarded full-image OCR outcome can be persisted.
- `ScannerPostExtractionOrchestrator` recognizes
  `presave_gemma_layout_owned_crop` as ownership proof.

### How Good It Is

This completes the core scalable authority split: Gemma owns visual ownership,
OCR owns exact text inside the Gemma-owned crop, and merge/save logic owns trust.
The implementation is layout-agnostic: it accepts a high-confidence Gemma layout
crop and rejects everything else as review-only.

### Remaining Risk

- If Gemma layout returns low-confidence or overly large bounds, the app will
  still save review-only rather than extracting automatically. That is the
  intended failure mode.
- Further quality depends on improving Gemma layout accuracy and modal rectangle
  bounds, not on loosening trust.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.domain.usecase.ExtractCouponUseCaseSingleScanRouteTest --tests com.example.coupontracker.domain.usecase.CouponUseCaseBoundaryTest --tests com.example.coupontracker.extraction.capture.CaptureOwnershipGateTest --tests com.example.coupontracker.ui.viewmodel.ScannerPostExtractionOrchestratorTest
```

Focused checks passed.

## 2026-07-02 - Shared Visual Ownership Proof

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponOwnershipModels.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/VisualOwnershipDetector.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParser.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldModels.kt`
- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/PreSaveVisualOwnershipUseCase.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/VisualOwnershipDetectorTest.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParserTest.kt`

### Why

AI Orch review classified the Gemma layout geometry recovery as a good
root-cause slice but not final modular architecture. The detector still lived
inside `VisionCropPreparer`, used raw Gemma layout string hints, and had no
shared proof contract for pre-save capture, verification, and future
multi-coupon routing.

### What It Solves

- Adds `OwnershipProof`, a first-class reusable visual ownership proof carrier
  with source, group type, bounds, confidence, reason, contained OCR span count,
  and ambiguity.
- Extracts the bright foreground modal detector into `VisualOwnershipDetector`
  under `extraction/ownership`.
- `VisionCropPreparer` now consumes `VisualOwnershipDetector` and carries the
  resulting proof on `VisionInput` instead of owning private detector logic.
- Pre-save Gemma evidence now records the ownership proof payload when geometry
  recovery supplies the active surface.
- Gemma layout recovery now uses tolerant structured `VisionLayoutIntent`
  parsing. Low-confidence or bad-bound Gemma JSON can still provide
  foreground/modal intent, but the worker no longer checks raw `"MODAL"` or
  `"FOREGROUND"` substrings.

### How Good It Is

Better modular architecture slice. It keeps Gemma as the structure/intent
signal, visual geometry as detector-backed ownership proof, OCR as exact text,
and merge as trust authority. It also creates the reusable proof object needed
for pre-save and multi-coupon lanes.

### Remaining Risk

- `OwnershipProof` is not yet consumed by every save boundary. Pre-save capture
  records it when available, but some capture and detected-crop paths still use
  older run-path/evidence checks.
- `VisualOwnershipDetector` still targets bright foreground surfaces over
  dimmed backgrounds. More detector variants are needed for dark, colored, or
  transparent foreground coupon surfaces.
- Device replay is still needed for the latest BE10X/UNI/IXIGO modal failures.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.ownership.VisualOwnershipDetectorTest --tests com.example.coupontracker.extraction.vision.VisionFieldJsonParserTest
```

Focused checks passed.

## 2026-07-02 - AI Orch Modularity Push Toward 90+

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/ownership/CouponSaveEligibilityPolicy.kt`
- `app/src/test/kotlin/com/example/coupontracker/extraction/ownership/CouponSaveEligibilityPolicyTest.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/capture/CouponBitmapPreflightProcessor.kt`
- `app/src/main/kotlin/com/example/coupontracker/util/CouponInputManager.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerMultiCouponBatchCoordinator.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/ScannerViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionForegroundRecovery.kt`
- `app/src/main/kotlin/com/example/coupontracker/worker/VisionCropPreparer.kt`
- `docs/knowledge-base/modularity-scorecard.md`
- `docs/knowledge-base/roadmap.md`

### Why

AI Orch set 90+ modularity as the next target. The codebase was improving, but
large orchestration classes still owned too many responsibilities and one
critical save gate still checked ownership proof locally through run-path/debug
strings.

### What It Solves

- Adds `CouponSaveEligibilityPolicy`, centralizing clean-save eligibility for
  capture ownership proof.
- Moves bitmap OCR/classification/multi-coupon/ownership-gate preflight out of
  `CouponInputManager`.
- Moves multi-coupon batch save orchestration out of `ScannerViewModel`.
- Moves foreground visual recovery out of `VisionCropPreparer`.
- Adds a durable modularity scorecard with current score and exact remaining
  gates to 90+.

### How Good It Is

Good modularity push. It improves real boundaries without changing extraction
behavior, and the new policy/test prevents UI orchestration from becoming the
owner of save authority again.

### Remaining Risk

- Overall modularity is now estimated at 74/100, not 90+. The extraction and
  ownership pipeline is stronger at roughly 84/100.
- `CouponInputManager` and `ScannerViewModel` are still too large for 90+.
- More save paths need to consume typed proof/policy directly.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

Both checks passed during the AI Orch pass.

## 2026-07-02 - Field Visibility Enforcement In Vision Merge

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldModels.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionFieldJsonParser.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionMergeDecision.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionOcrMergePolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/extraction/vision/VisionEvidenceMergePolicy.kt`

### Why

Gemma field-label prompts ask for `sv/dv/cv/ev` visibility booleans, but the
parser and merge layer were not honoring them. That meant crop OCR could still
verify a store, offer, code, or expiry even when Gemma explicitly said that
field was not visually visible in the foreground coupon.

### What It Solves

- Compact and nested field-label JSON now preserve field visibility.
- `VisionMergeDecision` blocks OCR verification for any field whose visibility
  boolean is explicitly `false`.
- `cv=false` prevents exact-code and no-code-state verification.
- `ev=false` prevents expiry parsing from crop OCR and yields `NOT_VISIBLE`.
- Debug evidence now records the field visibility map.

### How Good It Is

Good contract fix. It closes the gap between the prompt and trusted merge
behavior without adding brand/layout-specific rules. Omitted visibility stays
backward compatible for older responses; explicit `false` is authoritative.

### Remaining Risk

- If Gemma omits visibility booleans, legacy behavior remains in force.
- This protects verification/trust, but it does not by itself fix bad initial
  OCR save paths before verification runs.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.extraction.vision.VisionFieldJsonParserTest --tests com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicyTest
```

Focused checks passed.

## 2026-07-02 - Pre-Save Owned Foreground Extraction

### Files Changed

- `app/src/main/kotlin/com/example/coupontracker/util/CouponInputManager.kt`

### Why

The first capture ownership slice blocked mixed full-screen OCR from saving bad
fields, but a mixed screenshot with a provable foreground modal still needed a
positive pre-save extraction path. Without that, UNI/IXIGO-style screenshots
could become safe check items instead of extracting the owned foreground coupon.

### What It Solves

- Bitmap capture now reads OCR boxes during the quick OCR/classification phase.
- Before the capture ownership gate returns a safe block, it gives
  `OcrFirstCouponExtractor.extractFromOcr(...)` the full OCR text and OCR boxes.
- Only successful `owned_ocr_*` extraction results are accepted at this point.
- If no owned foreground result is proven, the safe block still prevents mixed
  background fields from being persisted.

### How Good It Is

Good end-to-end wiring slice. It keeps the scalable authority split: OCR boxes
can prove and extract a foreground/modal crop before save; full-screen universal
OCR still cannot pass through this gate unless ownership extraction succeeded.

### Remaining Risk

- This depends on ML Kit OCR box geometry. If OCR boxes miss the foreground
  modal, the app will still prefer a safe check item over a wrong save.
- Live device replay remains required to confirm the exact IXIGO and UNI GOLDX
  screenshots because unit fixtures cannot fully reproduce device OCR geometry.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

Both checks passed.
## 2026-08-06 - Immutable Capture Time and OCR Fallback Health

### Why

The universal deterministic pass used the intake capture timestamp, but its
progressive pass omitted that value and supplied `Bitmap.toString()` as an image
URI. Relative expiry could therefore be calculated from two different clocks,
and metadata lookup attempted to resolve an object identity. Separately, every
low-quality ML Kit result attempted Tesseract even after its process health gate
had disabled the engine, producing repeated failures for the same known state.

### What Changed

- Universal extraction carries an explicit durable source URI and a defensive
  copy of capture time into the progressive pass.
- Missing source identity remains empty; bitmap object identities are never
  treated as content URIs or metadata sources.
- Progressive extraction prefers supplied capture-time evidence and consults
  source metadata only when an explicit nonblank URI exists.
- `OcrCoordinator` checks secondary readiness before scheduling Tesseract and
  emits the unavailable-engine diagnostic once per coordinator lifetime.

### Quality and Remaining Risk

The change is source- and merchant-independent: all relative-expiry phrases now
share one temporal reference, and all OCR fallback predicates share the same
engine-health circuit breaker. The current context still models capture time as
`Date`; defensive copies prevent mutation across this boundary, while a future
domain-wide migration to epoch-based timestamp evidence can remove mutable
dates entirely. Explicit recovery of a disabled Tesseract engine still requires
a new engine/coordinator lifecycle or a separately designed health re-probe.

### Tests/Evidence

- Universal extraction tests verify that capture time and durable URI reach the
  progressive pass and that absent URI never becomes a bitmap identity.
- OCR coordinator tests verify repeated fallback predicates do not invoke an
  unavailable Tesseract engine and report its unavailable state only once.

## 2026-08-06 - VLM Geometry and Crop-Evidence Contract Hardening

### Why

Gemma could correctly describe foreground intent while omitting usable bounds,
and crop OCR could contain an exact code or expiry while the field-state pass
claimed `NO_CODE_NEEDED` or `NOT_VISIBLE`. These responses are useful diagnostic
signals, but neither may become ownership or a trusted field bundle.

### What Changed

- Layout output now carries `layout-v2` diagnostics for normalized and legacy
  parser paths. Missing, non-positive, out-of-source, or final-field-bearing
  layout cards produce no ownership region.
- Existing raw vision extraction is preserved so coupon-schema cleanup cannot
  strip layout cards before structural parsing.
- Crop merge records `field-state-v2` plus stable contradiction reasons.
  Unsupported VLM exact text and OCR/VLM state disagreements route the bundle
  to review while preserving crop-owned OCR exact evidence.

### Quality and Remaining Risk

This is merchant- and layout-independent contract enforcement. It does not
improve model recall; malformed topology still requires deterministic visual
surface recovery or user review. Candidate verification is currently OCR-only,
so the contradiction matrix applies to the VLM verification path until a
candidate-scoped VLM adapter is wired to typed field evidence.

### Tests/Evidence

- Focused layout/parser and vision merge suites cover geometry-less modal
  intent, invalid bounds, forbidden final fields, unsupported VLM codes, OCR
  code versus no-code state, and OCR expiry versus not-visible state.
- The focused 56-test suite passed with Java 17.
## 2026-08-06 - Candidate Pipeline Activation and Pre-Commit Trust

### Why

Device evidence showed that the candidate-first foundation could be present but
inactive: an unset preference resolved to `OFF`, so a repeated-section screenshot
used the legacy full-image path and reached the form before ownership validation.
The candidate commit boundary also re-evaluated caller-supplied validation without
requiring a persisted bundle decision.

### What Changed

- New installations default to `AUTHORITATIVE_REVIEW_ONLY`; `OFF` remains an
  explicit rollback mode.
- A compile-time release policy downgrades single/multi auto-save modes to review
  only until their independent acceptance gates are opened.
- Sessions persist configured mode, effective mode, downgrade reason, and
  pipeline version, and the review UI surfaces that state.
- Candidates persist a versioned bundle decision and reason. Automatic commit
  requires the persisted `ACCEPT`, `VALIDATED` state, matching effective mode,
  crop artifact, boundary/ownership proof, required accepted span provenance,
  and a fresh commit-time policy decision.
- Legacy image intake records its route and typed mode in its diagnostic session.
- A fused hybrid detector output is now one producer, not two invented contour
  and OCR producers. Independent boundary proof requires another real producer.
- Candidate identity is derived from region type and geometry, so proposal
  ordering alone cannot change the idempotency boundary.

### Quality and Remaining Risk

This closes the observed activation and false-proof gaps generically without
merchant or screenshot-specific routing. Auto-save intentionally remains closed;
the current safe outcome for unresolved candidates is durable review. Geometry
IDs are stable for a durable normalized source but a future detector-version
migration may need a normalized-bound matching policy for small boundary drift.

### Evidence

- Focused release-policy and coordinator unit tests pass with Java 17.
- Candidate scene-graph tests cover false fused provenance and order-stable IDs.
- `scripts/check_candidate_pipeline_invariants.py` checks the commit-time guards.

## 2026-08-08 - Candidate-Scoped VLM Visual-State Evidence

### Why

Candidate verification previously stopped after crop OCR. That made candidate
ownership durable, but it did not satisfy the authority contract for visually
grounded absence states, and the candidate evidence table contained no typed
record of model success, failure, or contradiction.

### What Changed

- Candidate verification now runs Gemma only against the persisted crop bitmap
  and passes only that crop's OCR anchors.
- The model is restricted to layout/visibility/code-state/expiry-state output.
  Exact model text is never copied into candidate fields or evidence values.
- Typed `VLM_VISUAL_STATE` evidence records the versioned result. Disabled,
  missing, timeout, inference, schema, and contradiction failures persist a
  rejected result and route the candidate to review.
- Bundle validation requires a successful, contradiction-free crop visual state
  only when absence or unresolved ownership depends on it. Independently owned
  OCR-exact PRESENT code and expiry bundles do not run Gemma.
- The compile-time single/multi auto-save release switches remain false.

### Quality and Remaining Risk

The adapter is source- and merchant-independent and closes the candidate VLM
authority gap without giving the model exact-text authority. The current model
runtime is still Gemma-specific; supporting another visual runtime should be a
new implementation behind the same crop-only result contract. Device smoke
evidence is still required for latency, cancellation, and memory pressure on
real hardware before either auto-save release switch can open.

### Tests/Evidence

- Focused tests cover verified typed evidence, no exact VLM mutation, OCR code
  versus no-code, OCR expiry versus not-visible, unsupported exact VLM text,
  disabled/missing models, malformed output, timeout, and bundle-policy gates.
- Main debug Kotlin compilation passes with Java 17.

## 2026-08-08 - Lean Candidate Retry and Intake Reconstruction

### Why

WorkManager is at-least-once and survives process death, so candidate work must
decide from persisted session/candidate state whether it should proceed before
running crop OCR or commit. The intake audit also found a real duplicate: the
scanner camera callback invoked the same scan both inside `CameraView` and in
its parent callback. Shared inputs lost their `SHARE_INTENT` source, and shared
PDFs were not routed to the rendered-page adapter.

### What Changed

- A pure candidate execution policy makes terminal sessions and terminal
  candidates no-ops before OCR, and rejects stale/full-source crop identities.
- Layout restart reconstruction re-enqueues unfinished `SELECTED`, `EXTRACTING`,
  or `VALIDATED` candidates only when they still have an uncommitted crop.
- The duplicate inner camera scan was removed; one capture now creates one
  intake request.
- Scanner and batch items preserve typed `SHARE_INTENT` provenance, while
  shared PDFs route through batch PDF detection and `PDF_PAGE` rendering.
- Static invariants now forbid candidate-stage direct Coupon repository writes,
  require coordinator routing tokens for scanner/gallery/Smart Capture/batch/
  share/PDF, and reject duplicate camera callback intake.

### How Good It Is

This uses existing Room candidate state plus WorkManager unique identities. No
lease table was added because a concurrent real-Room test proved the current
transaction and idempotency-key boundary serializes duplicate commit attempts:
one repository write succeeds and the other reconstructs the linked coupon ID.

### Remaining Risk

- WorkManager remains the process-restart scheduler; there is no separate app-
  startup sweep for sessions whose WorkManager database was externally cleared.
- Explicit user saves in Scanner, Coupon Form, and QR flows still write through
  their user-confirmed save use cases. They are not candidate auto-save bypasses,
  but should remain outside automatic extraction paths.
- Real-device share-provider and PDF-provider compatibility still needs smoke
  coverage because JVM tests cannot reproduce every external URI provider.

### Tests/Evidence

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest --tests com.example.coupontracker.worker.CandidateWorkerExecutionPolicyTest --tests com.example.coupontracker.domain.usecase.CommitProcessingCandidateUseCaseIdempotencyTest --tests com.example.coupontracker.util.CouponInputManagerCandidateIntakeTest --tests com.example.coupontracker.ui.viewmodel.BatchSelectedImageManagerTest
python3 scripts/check_candidate_pipeline_invariants.py
git diff --check
```

All focused tests and invariants passed. Single- and multi-candidate auto-save
release switches remain `false`.

## 2026-08-08 - Candidate Regression Corpus Is Now a Hard Gate

### Why

The previous Android smoke path treated absent registered screenshots as a
soft `missing_asset` result, and two instrumented tests used
`multi_coupon_fixture.png`, a uniform gray placeholder. That could produce a
green report without exercising candidate ownership, crop extraction, or Room
state. The five externally supplied modal/mixed-card screenshots referenced by
`regression_expected.json` are not present in the repository's test assets, so
their behavior must not be claimed as verified.

### What Changed

- Registered external regression images now fail the Android test when absent
  or undecodable; the harness no longer emits a successful soft-missing row.
- A hash-pinned structural manifest registers the three real canary screenshots
  that currently exist. It records normalized coupon surfaces and explicitly
  keeps every outcome review-only with Coupon commits forbidden.
- The candidate device harness calls `CouponProcessingCoordinator`, waits for
  WorkManager, then asserts persisted source identity, session/candidate state,
  bounded crops, candidate-scoped evidence, and zero Coupon writes in Room.
- JVM manifest validation checks PNG signature/IHDR, content hash, minimum file
  size, normalized annotation validity, and rejects the known gray placeholder
  hash. Android instrumentation additionally checks sampled luminance variance.
- Instrumented region/OCR tests now use the real Swiggy canary rather than the
  gray placeholder. No merchant-specific production routing was added.

### Evidence and Remaining Risk

The JVM manifest test and Android-test compilation pass with Java 17. On a Moto
g82 5G running Android 13, the real Kapiva canary reached the durable candidate
pipeline in `AUTHORITATIVE_REVIEW_ONLY` mode, but failed the structural gate:
no persisted COMPLETE/CARD candidate overlapped the annotated coupon surface
(`bestIoU=0.0`). This is useful red evidence that the current proposal/fusion
implementation does not yet satisfy the corpus contract; the fixture must not
be weakened to hide it, and auto-save gates remain closed.

The exact external assets still required are:

- `regression/be10x_foreground_modal_no_code.png`
- `regression/uni_goldx_no_code_modal.png`
- `regression/ixigo_exact_code_modal.png`
- `regression/airtel_ikea_mixed_expiry_guard.png`
- `regression/lenskart_home_eye_no_code_modal.png`

Once those original bytes are supplied, add hashes and structural annotations
before using them in acceptance claims. Do not synthesize substitutes or infer
brand-specific extraction rules from their filenames.

## 2026-08-08 - Bounded OCR Geometry and Independent Boundary Provenance

### Why

The candidate proposal engine obtained bounded `OcrTextSpan` values, flattened
them into text, and then invoked the legacy anchor segmenter with no geometry.
That segmenter estimated Y coordinates from line indexes and could turn a
coupon in the middle of a screenshot into a broad top-edge region. The
heuristic regionizer then wrapped the same OCR-derived region as `LIST_GRID`,
and source-label counting incorrectly treated the derived copy as independent
boundary agreement.

### What Changed

- Candidate layout now supplies its original OCR boxes to the hybrid detector.
- A merchant-independent spatial segmenter groups nearby bounded spans, retains
  edge-touching regions as partial proposals, ignores unrelated chrome without
  coupon signals, and returns no full-image fallback of its own.
- OCR span indexes survive hybrid fusion into region proposals and are recorded
  in persisted ownership diagnostics using the global OCR evidence IDs.
- Region proposals now carry boundary provenance separately from detector
  labels. Heuristic proposals derived from a hybrid/OCR region inherit that
  provenance, so `OCR_ANCHOR + LIST_GRID` cannot validate a boundary when both
  are the same observation.
- Full-image fallback remains non-owning, partial proposals remain exclusion
  zones, and all candidate auto-save release flags remain closed.

### Tests/Evidence

Focused JVM tests cover real-coordinate preservation, peer grid separation,
edge partial retention, chrome rejection, stable scene-graph behavior, and
shared-origin boundary rejection. The focused suite passes with Java 17.

### Remaining Risk

Bounded OCR is still a proposal source, not positive boundary proof. A candidate
derived only from OCR remains ambiguous until an independent visual boundary or
valid modal proof agrees. Real-device corpus reruns remain required to measure
OCR box quality and tune generic spatial thresholds before auto-save rollout.

## 2026-08-08 - Candidate Rollout and Worker Failure Semantics

### Why

The installed mode defaulted to `AUTHORITATIVE_REVIEW_ONLY`. Closed automatic
save gates also downgraded writing modes to review-only, so the candidate path
could never produce the normal automatic result. Worker exceptions were then
recorded as successful review outcomes, which prevented WorkManager retries.

### What Changed

- New and invalid preferences default to `OFF`; the obsolete review-only value
  is migrated to `OFF` and is no longer authoritative.
- Closed single/multi release gates downgrade to `SHADOW`, never to a user
  review workflow. The gates are BuildConfig-backed Gradle release properties,
  so they can be deliberately opened after acceptance without changing domain
  policy code.
- Source, layout, and crop-extraction workers retry failures for at most three
  total attempts. Exhaustion records internal `FAILED` state and performs no
  Coupon write.
- Ownership ambiguity, crop identity mismatch, visual contradictions, and
  rejected bundles terminate internally instead of creating review work.
- Shadow validation uses the same structural bundle rules as authoritative
  processing while still committing zero Coupons.

### Release Switch and Remaining Risk

After the single-coupon acceptance suite passes, build with
`-PcandidateSingleAutoSaveEnabled=true` and configure
`AUTHORITATIVE_SINGLE`. Multi-candidate writes additionally require
`-PcandidateMultiAutoSaveEnabled=true` and `AUTHORITATIVE_MULTI`; the multi gate
cannot open unless the single gate is also open. Both properties remain false
by default. Real-device corpus evidence is still required before either switch
is used for a release build.

## 2026-08-08 - Internal Pipeline, Normal Product Flow

### Why

Candidate/session diagnostics had leaked into the product as processing inbox,
review, selection, confidence, rejection-reason, and layout-retry screens. That
made users operate the extraction implementation even though upload should be
an automatic product action. The legacy scanner also retained a multi-coupon
preview/confirm gate.

### What Changed

- Removed processing-session inbox/review routes, screens, view models, Home
  entry points, and user-reviewed candidate use cases.
- Removed the legacy multi-coupon preview/selection activity and its dead
  coordinators. Untrusted legacy multi-coupon outcomes now release resources,
  reset the scanner, and write nothing.
- Authoritative scanner, gallery, Smart Capture, batch, share, and form adapters
  now treat durable-session creation as one internal completion event and
  return to Home without exposing candidate state or technical messages.
- Added a static invariant that rejects reintroduction of candidate-review
  product surfaces, routes, or reviewed-candidate use cases.
- Updated the Android screenshot harness to run the candidate pipeline in
  `SHADOW`: it requires durable crops and candidate evidence while asserting
  zero Coupon writes. The removed review-only mode can no longer make the smoke
  test silently run with the pipeline disabled.
- Intake routing now uses the coordinator's effective release mode, not the
  configured preference. If an authoritative preference is downgraded because
  its release gate is closed, shadow evidence runs and the legacy writer stays
  active; uploads cannot silently disappear behind a closed gate.

### Evidence and Remaining Risk

Java 17 main and Android-test compilation, focused geometry/worker/coordinator/
scanner tests, and the static invariant pass. No ADB device was connected for
the real screenshot instrumentation rerun, so single and multi automatic-save
release gates remain closed. The default installed mode remains `OFF`; this is
a deliberate rollback posture, not an acceptance claim for automatic writes.

## 2026-08-08 - Extraction Failures Are Not Coupons

### Why

An unresolved multi-card upload was converted into a synthetic Coupon with
`Unknown Store`, `Multiple coupons could not be isolated`, and raw ownership
diagnostics. That internal record was then persisted and rendered on Coupon
details. The first loss was the failure-to-Coupon conversion, not the details
screen formatting.

### What Changed

- Replaced synthetic review Coupons with a typed blocked preflight result.
  Ambiguous layout, failed isolation, and unowned full-image OCR now create no
  Coupon object, preview, or database write.
- Removed the full-image fallback review-Coupon factory and save use case.
- Added shared repository and save-use-case guards so old or newly attempted
  internal processing artifacts cannot appear in product queries or mutate the
  Coupon table.
- Removed extraction cleanup, verification, and debug controls from Coupon
  details. Diagnostics remain in logs and typed processing state.
- Added static invariants that reject future failure-to-Coupon factories and
  require the shared visibility and persistence guards.

### Evidence and Remaining Risk

Java 17 main and unit-test Kotlin compilation pass. Existing synthetic rows are
hidden non-destructively rather than deleted, preserving rollback safety. A
connected-device install and screenshot rerun are still required to verify the
exact product flow on the user's handset.

## 2026-08-08 - Model-Optional Proof for an Isolated Coupon

### Why

The emulator corpus initially produced zero Coupons. The safety gates worked,
but the pipeline had no usable boundary source when the packaged visual
detector was a placeholder and MediaPipe Gemma attempted an unavailable OpenCL
path. ML Kit also returned many token-sized OCR blocks, so exact code and expiry
labels were not reconstructed as spatial lines. Treating zero writes as
successful extraction was incorrect.

### What Changed

- Added spatial OCR line reconstruction without changing OCR's exact text.
- Added a generic isolated-field-cluster proposal that is eligible only when
  there is exactly one coherent labelled code cluster and one expiry cluster.
  Multiple, competing, or unlabelled code-like clusters remain ineligible.
- Made that proof a boundary source for clean isolated coupons; it is not a
  full-image sentinel and contains no merchant- or screenshot-specific rule.
- Bound reconstructed expiry evidence back to the contributing crop OCR spans,
  and accepted ordinary punctuation such as a comma in an absolute date.
- Made commit finalization tolerate terminal failed non-owning siblings and
  link a later idempotent session to the existing Coupon after revalidating the
  current candidate's evidence and bundle.

### Evidence and Remaining Risk

On the emulator, the clean Kapiva fixture produced an `AUTO_SAVED` candidate
and Coupon 1 with the crop-owned store, offer, code `KAPW1M3LAFAHSE`, and
expiry 31 May 2025. The visible Coupon details screen matched the fixture.
Focused proposal, OCR reconstruction, date, worker-policy, and transactional
commit tests pass. This proves the clean isolated model-optional path, not the
entire corpus. Multi-card, modal, partial-card, and visually ambiguous layouts
still require a working generic boundary detector or Gemma image runtime; their
automatic-save gate must stay closed until their corpus gates pass.

## 2026-08-08 - Model Installation Is Not Runtime Readiness

### Why

Settings reported the Gemma model as ready solely because its file existed.
On the local Android emulator, a real image request initialized the MediaPipe
runtime but failed while attaching the vision GPU delegate because the emulator
does not expose the required OpenCL runtime. As a result, layout processing
could repeatedly attempt an inference path that could never execute, while the
UI implied that Gemma had been tested.

### What Changed

- Added persisted, model-signature-scoped runtime health with explicit
  `NOT_TESTED`, `READY`, `INCOMPATIBLE_RUNTIME`, and `FAILED` states.
- Added a Settings action that runs real image inference rather than checking
  only model presence. Incompatible native-runtime errors are summarized for
  users without exposing a native stack trace.
- Gemma layout is enabled only after that probe succeeds. An incompatible
  runtime is capability-gated so later candidate jobs keep their safe OCR and
  deterministic paths without repeatedly invoking the known-broken delegate.
- Removed visible Qwen/model-download promotion from Home and replaced the
  mixed model card in Settings with one Gemma-specific management surface.
- Candidate-created Coupons now persist crop-OCR field trust so product actions
  such as copying an owned exact code reflect the provenance that authorized
  the commit.
- Candidate commit idempotency now verifies that a linked Coupon row still
  exists. A dangling link is repaired by re-running the guarded repository
  commit instead of returning a nonexistent Coupon ID.
- The device screenshot harness now treats `VALIDATED` as terminal in shadow
  mode. Previously it waited forever after a successful shadow verification.
- Coupon details render the complete owned crop with fit scaling; the compact
  preview no longer clips evidence at the top and bottom.

### Evidence and Remaining Risk

The Settings probe reached `GEMMA_VISION_STAGE_STARTED` with an actual bitmap,
then failed at the emulator's missing OpenCL delegate before model inference.
This is a genuine negative runtime result, not proof that Gemma extracted the
coupon. Unit coverage checks runtime-error classification, owned crop-OCR trust,
and commit idempotency. Genuine Gemma vision inference still requires supported
Android GPU hardware or a deliberate migration to a runtime/model format that
supports the target emulator; deterministic extraction success must not be
reported as Gemma success.

## 2026-08-08 - External Voucher Corpus Exposed Field-Role Confusion

### Why

The registered fixtures were too small to measure realistic coverage. Running
all 41 images from the repository's `Coupons ` directory showed that safe
ownership rejection and correct extraction are different outcomes. The fast
layout ensemble rejected multi-card/list/grid screenshots without writing, but
18 isolated detail screenshots reached crop validation. Several of those crops
then selected prominent nouns such as `Extra`, `Smartwatches`, `Minimum`, or
`Radiance` as the merchant and truncated multi-line offers. Mere OCR presence
was being mistaken for semantic field ownership.

### What Changed

- Added an instrumentation corpus runner that sends every external screenshot
  through the persisted coordinator and WorkManager pipeline in shadow mode,
  asserts zero Coupon writes, and records sessions, candidate geometry, crop
  OCR, field evidence, eligibility, and rejection reasons.
- Added a crop-only field-role resolver. Merchant evidence must now occur in a
  generic commercial role such as `at/from/on ...`, `by ...`, or
  `purchase of ...`; arbitrary headings and offer nouns cannot authorize the
  merchant field.
- Reconstruct the offer from the contiguous crop-owned offer block before the
  code/CTA/expiry boundary so percentage modifiers and qualification lines are
  not silently discarded.
- Candidates whose crop has no merchant-role evidence remain ineligible. The
  resolver contains no merchant names or coupon-specific routing.

### Evidence and Remaining Risk

The first 41-image emulator shadow run produced 23 safe failures and 18
isolated crops with zero Coupon writes. It proved a real geometry miss for
`Screenshot_20250502-192634.png`: the detector proposed a small control strip
and a partial neighbor rather than the complete Times Prime surface, then
correctly refused to save. Field inspection found the role-confusion defects
above, and focused resolver tests now cover commercial-role selection,
multi-line offer reconstruction, and rejection of an unowned prominent noun.
Gemma was not attempted for this corpus because the emulator runtime is already
classified `INCOMPATIBLE_RUNTIME`; list/grid recovery therefore remains
unverified and multi-candidate auto-save must stay closed.

After the field-role correction, the final detailed emulator run still wrote
zero Coupons in shadow mode. It produced 18 isolated crops: 17 passed the full
single-candidate eligibility predicate and the OTTplay crop was correctly
rejected because its owned crop contained no merchant-role evidence. The
accepted evidence now resolves the earlier failures to `PUMA`, `ACWO`, `aha`,
`AJIO`, `Virgio`, and `Nykaa`, with complete crop-owned offer blocks. A domain-
only Minimalist crop resolves to the supported host identity `beminimalist`;
canonical display naming from logo-only visual evidence remains a VLM/crop-
boundary improvement rather than an OCR authority shortcut.

An authoritative rerun then created or linked 17 real Coupons and rejected 24
uploads without writes. It exposed a lifecycle inconsistency: six sessions
were left `REVIEW_REQUIRED` after their selected candidate was `AUTO_SAVED`
because terminal partial-card exclusion zones were included in the review
count. Commit finalization now counts only actual `REVIEW_REQUIRED` candidates;
partial zones remain terminal ownership guards. The next full authoritative
rerun produced 17 `COMPLETED`, 24 `FAILED`, zero review sessions, and zero
duplicate Coupon rows.

## 2026-08-09 - Home Cards Must Not Re-Summarize Extracted Descriptions

### Why

The Coupon table and details screen contained the complete crop-owned offer,
but Home cards displayed only values such as `50% Off` or `40% Off`. The loss
occurred after persistence: `CouponUiMapper` applied a regex summary and a
44-character truncation before passing text to the card. The card container
also stayed at a 150dp minimum while a two-line description plus code and
expiry needed more vertical space, causing the bottom row to clip.

### What Changed

- Home mapping now preserves the complete formatted description and performs
  only whitespace normalization. Generic placeholder text still uses the
  existing localized fallback.
- Wallet/list cards use a 190dp minimum height so two description lines, code,
  and expiry remain visible. Compose still applies a two-line visual ellipsis;
  it no longer mutates the underlying display string.
- Added focused mapping tests proving that long PUMA and Kapiva descriptions
  are not collapsed to percentage-only summaries.

### Evidence and Remaining Risk

The updated emulator Home screen exposes the full PUMA description
`Get Upto 50% Off* + Extra 33% Off at PUMA` and the complete Minimalist-domain
description in accessibility output. Visual inspection confirms code and
expiry rows are no longer clipped on two-line cards. Very long descriptions
still receive a two-line UI ellipsis by design and remain fully available on
Coupon details.

## 2026-08-09 - Emulator Corpus Code Must Stay Outside Production Orchestration

### Why

The 41-image emulator audit was useful, but its first implementation lived as
one large method inside the general extraction smoke test. At the same time,
`CandidateVerificationWorker` combined crop OCR, field provenance, visual-state
verification, validation, session settlement, and commit orchestration. Neither
problem changed extraction behavior, but both made future pipeline changes
harder to review and easier to couple accidentally to test-only concerns.

### What Changed

- Moved the external screenshot corpus into a dedicated instrumentation test
  with a separate JSON report builder. The regular smoke test now contains only
  registered app fixtures; shared WorkManager/session waiting is a small test
  helper.
- Split crop OCR, deterministic field resolution, visual-state verification,
  conflict counting, and candidate-scoped evidence construction into
  `CandidateCropExtractionService`. It has no DAO or Coupon-writing dependency.
- Split terminal candidate/session state settlement into
  `CandidateSessionFinalizer`. It has no OCR or model dependency.
- Reduced `CandidateVerificationWorker` to orchestration and preserved the
  transactional `CommitProcessingCandidateUseCase` as the only Coupon writer.
- Added focused tests for crop-scoped conflict/evidence behavior and terminal
  authoritative/shadow session settlement.

### Evidence and Remaining Risk

Production and Android-test Kotlin compilation pass after the split, along with
the focused service/finalizer tests and the full debug unit suite. The split is
behavior-preserving: it adds no brand rule, detector threshold, emulator bypass,
direct database seed, or alternate extraction path. After reinstalling both
APKs without clearing app data, the dedicated authoritative corpus test passed
all 41 images: 17 sessions completed and linked Coupons 1 through 17, 24 failed
closed with `NO_TRUSTED_CANDIDATE`, 18 crop artifacts and 90 evidence rows were
observed, and zero new Coupon rows were written on the idempotency rerun.

## 2026-08-09 - Stabilization Release Must Fail Visibly and Keep Candidate Writes Closed

### Why

An authoritative device-test build was installed over normal app data with the
single-candidate write gate open. Gallery intake correctly created sessions,
but ambiguous layouts finished as `NO_TRUSTED_CANDIDATE`. Upload, Scanner,
Smart Capture, and Form treated both session acceptance and `NoCoupon` as a
successful UI outcome and navigated away before the terminal state was known.
The result looked like a broken picker even though the first loss was the
accepted-as-success UI transition followed by a fail-closed layout result.

Gemma setup also invalidated runtime health after Qwen import instead of Gemma
import, leaving successful Gemma imports with stale install/runtime state.

### What Changed

- Release variants hard-close both candidate auto-save gates even when a local
  Gradle property was previously used for device experiments. Debug variants
  remain the only place where the explicit experimental property can open them.
- `NoCoupon` is now a visible extraction error in Upload, Smart Capture, and
  Coupon Form; it is never translated into background-processing success.
- Gemma import success invalidates and refreshes Gemma runtime health; Qwen
  import no longer mutates Gemma health.
- Settings uses the established combined Qwen/Gemma model manager again so the
  stabilization release does not hide an existing model path.

### Remaining Risk

Authoritative candidate UI still needs a real session observer before its gates
can open: `ACCEPTED` is not a terminal success state. The stabilization release
therefore keeps legacy extraction as the only user-visible writer while
candidate processing remains off by default or shadow-only after a stale test
preference is downgraded by the closed release gates.

## 2026-08-09 - Phone Corpus Exposed Layout Truncation and Cross-Card Field Ownership

### Why

Six structurally different screenshots were processed on a Moto G82 with the
installed Gemma model. Gemma inference completed, but layout responses ended at
508-543 characters with unterminated JSON, so parsing produced zero VLM
proposals. OCR bands then dominated dense list/grid geometry. More critically,
an IKEA crop crossed its action row and included `EXPIRES IN 243 DAYS` from the
following IDFC surface; the bundle was incorrectly marked auto-save eligible.
Kapiva code evidence also changed `KAPW1M3LAfAhSe` into an uppercased and later
misread value. These were shared contract failures, not merchant-specific
failures.

### What Changed

- Gemma layout now uses a compact geometry-only response contract, omits global
  OCR from the layout request, has sufficient shared image/prompt/output context,
  and reports response completeness while still rejecting malformed JSON.
- OCR anchors can contribute text spans but cannot own complete candidate
  geometry. Direct surface proposals own bounds; partial OCR edge regions remain
  ambiguous exclusion zones.
- Candidate exact code and expiry fields must remain in the same visual section
  as store/offer evidence. Crossing a generic action-row boundary rejects that
  field before provenance, validation, or commit.
- Redeem-code persistence preserves OCR case and character identity; a separate
  comparison key is used only for matching and deduplication.
- Timestamp evidence no longer promotes generic EXIF modification time to
  `EXIF_HIGH`; metadata-free retries keep the immutable session intake time.
- Warm and cold shares use a durable request ID consumed exactly once by the
  scanner.
- Existing typed session/candidate state now provides atomic worker stage claims
  and stale-lease recovery without a new table or schema migration.

### Evidence and Remaining Risk

Focused tests cover malformed layout output, geometry authority, warm-share
identity, exact case-sensitive codes, timestamp provenance, worker leases, and
cross-action-boundary code/expiry rejection. Automatic-save release gates remain
closed until the real-device corpus confirms nonzero parsed Gemma proposals and
zero cross-card associations with the combined build.

The combined build was subsequently exercised against all six screenshots on
the Moto G82 in `SHADOW`. The instrumentation test passed in 479 seconds and
performed zero Coupon writes. Two Gemma layout calls returned complete JSON in
roughly 110-112 seconds; one call timed out at 120 seconds and failed closed to
a non-owning full-image sentinel. The corpus produced no parsed VLM proposals,
so model latency and layout usefulness are still release blockers.

The persisted evidence proved that the IKEA expiry was rejected while its code,
store, and offer remained crop-owned. It also preserved the exact Kapiva code
`KAPW1M3LAfAhSe`. The first action-boundary version treated the `COPY` control
beside a code as a card terminator, which incorrectly rejected valid detail-page
expiries. `COPY` is now treated as part of the code row; only terminal navigation
actions such as Details/Redeem/Claim separate sections. A focused regression
test covers this generic detail-page structure. Auto-save gates remain closed
because the corpus still has zero usable Gemma surface proposals and a high
model timeout/latency rate.

A later fresh diagnostic established why completed Gemma calls still yielded
zero proposals. The model found one or two surfaces but returned duplicate
whole-screenshot bounds, first as `[x,y,w,h]` and later as object coordinates in
the common 0..1000 vision scale. The parser now accepts both compact forms and
normalizes consistent 0..1000 `bounds`, while legacy pixel `box` responses keep
their old path. Duplicate regions collapse, and near-full geometry remains
unusable/non-owning. The response deadline is 150 seconds; calls that still fail
to terminate route safely to the sentinel/recovery path rather than retrying
inside the detector.

The final combined `final-six-fixed` Moto G82 run completed six fresh sessions
in 489 seconds with zero Coupon writes and no crash. Kapiva and Lenskart detail
candidates reached `VALIDATED` with exact crop-owned codes and expiries. The
IKEA candidate rejected the neighboring IDFC expiry, partial candidates remained
non-saveable, and full-image/model failures produced no owned crop. Gemma
returned only near-full geometry on completed calls and timed out on two calls,
so it supplied zero trusted regions. Automatic gates therefore remain closed;
the safety pipeline is proven, but this Gemma artifact is not a reliable box
detector for the supplied corpus.

The same device run exposed a stale/double recovery-dismiss race. Recovery
dismissal is now transactional and idempotent for missing, linked, terminal, or
otherwise nonrecoverable candidates, with zero Coupon writes. The compact Home
attention card and existing manual-entry form remain the only recovery UI.

## 2026-08-09 - Shared Images Need a Durable Request Identity

### Why

Single-image shares were handed to Scanner through a preference that Scanner
read only from `LaunchedEffect(Unit)`. A warm `ACTION_SEND` could update that
preference while the existing Scanner composition stayed alive, so the new
image was never scanned.

### What Changed

- The existing app-owned cache copy remains the source passed to extraction.
- The pending URI is now paired with a request ID in one small durable store.
- Scanner navigation carries that ID and Scanner consumes only the matching
  request, exactly once. A new warm share therefore changes the effect key.
- Activity recreation no longer re-enqueues its original launch intent, while
  legacy URI-only pending requests are upgraded in place.

### Evidence and Remaining Risk

Focused Robolectric tests cover matching-ID consumption, mismatch rejection,
exactly-once behavior, legacy handoff upgrade, and route identity. This change
does not alter camera/gallery extraction or any OCR, model, ownership, or save
policy. Batch/PDF shares retain their existing separate handoff.

## 2026-08-09 - OCR Bands Are Evidence, Not Candidate Geometry

### Why

Dense lists and grids produced high-confidence OCR text bands that could win
scene fusion over a lower-confidence full card surface. The resulting narrow
crop was not a coupon boundary. A derived list/grid copy could also appear to
add boundary evidence even though it came from the same OCR detector.

### What Changed

- Scene fusion now selects candidate bounds only from surface-capable proposals
  (contour, visual/Gemma surface, modal, isolated full-field cluster, or a
  surface-backed grouped proposal).
- OCR anchors still contribute span evidence and may corroborate a real
  surface, but cannot own complete candidate bounds.
- Complete OCR-only bands are dropped from the candidate scene. Edge partials
  remain ambiguous exclusion zones so their fields cannot leak into neighbors.
- Independent boundary agreement now counts direct detector origins; derived
  list/grid and fused wrapper proposals cannot impersonate extra detector votes.

### Evidence and Remaining Risk

Fifteen focused scene-graph tests pass, including synthetic dense-band,
surface-ownership, exactly-derived evidence, sentinel, modal, partial, overlap,
and padding cases. This remains fail-closed when no surface detector succeeds;
layout/model recovery must supply a real surface instead of promoting OCR text.

## 2026-08-09 - Failed Candidate Sessions Need a Small User Recovery Loop

### Why

Ambiguous candidates correctly performed zero Coupon writes, but the removed
review inbox left authoritative failures invisible and permanently unresolved.
Users had no way to confirm fields or reject the candidate.

### What Changed

- Home observes only unresolved candidates from authoritative failed/review
  sessions; shadow diagnostics and completed sessions remain invisible.
- One compact Home card opens the existing Manual Entry form with the persisted
  candidate crop (or durable source) and proposed candidate-scoped fields.
- User confirmation saves through one Room transaction, links the candidate,
  records typed `USER` evidence for all four required fields, and settles the
  session. Dismissal rejects the candidate and writes no Coupon; stale or
  repeated dismissals are transactional no-ops so UI/worker races cannot crash.
- The path reuses Home and Manual Entry instead of restoring a separate review
  inbox or adding an alternate automatic extraction route.

### Evidence and Remaining Risk

Focused in-memory Room tests cover user commit/provenance, zero-write rejection,
double-dismiss idempotency, stale worker transitions, and suppression of
shadow/completed diagnostics. Main Kotlin compilation and the five focused
tests pass. Zero-candidate layout failures still have no crop
to review and require a fresh upload; this path intentionally does not invent a
candidate from the full image.

## 2026-08-09 - Proposal-First Gemma Layout Recovery

### Why

Device evidence showed that Gemma inference could run successfully yet still
return duplicate near-full-screen boxes, while other calls exceeded the layout
deadline. Supporting more coordinate encodings fixed observability, not the
first loss: a general generative VLM was being asked to act as a precise object
detector. Those boxes could not safely become candidate ownership.

### What Changed

- `CandidateLayoutProposalEngine` no longer calls
  `VlmCouponLayoutDetector` or converts Gemma coordinates into authoritative
  proposals.
- Existing detector output is adapted through `RegionProposalGenerator` and a
  small generic pixel-boundary generator measures high-contrast surfaces around
  seeds without inspecting merchant names or coupon text.
- Stable fused-region IDs are rendered on a disposable image. Gemma receives at
  most 12 known IDs and may return only role, completeness, foreground/modal
  state, and confidence.
- The `layout-adjudication-v1` parser rejects unknown, duplicate, or missing IDs,
  coordinates, exact coupon fields, extra keys, malformed states, and partial
  responses. Gemma can rank measured geometry but cannot move it or upgrade a
  partial surface.
- Scene fusion retains direct geometry origins. OCR bands, derived layout rows,
  `GEMMA_LAYOUT`, isolated OCR clusters, and full-image sentinels cannot own
  complete geometry.
- If no measured non-sentinel surface exists, Gemma is skipped because there is
  nothing safe to adjudicate; the session follows the existing recovery path
  with zero Coupon writes.

### Quality, Evidence, and Remaining Risk

This is a generic architectural correction rather than a prompt, merchant, or
coordinate-format patch. Focused tests cover strict ID authority, forbidden
geometry/text output, stable identity, partial-surface downgrade, unchanged
bounds, visual surface measurement, flat-image rejection, modal ownership, OCR
evidence, and sentinel behavior. The full `:app:testDebugUnitTest` suite passes.

Device corpus evidence for the new adjudication route is still required before
opening automatic save gates. The pixel surface detector is intentionally
strict; missed boundaries must increase safe recovery volume rather than create
wrong saves. Measure proposal recall and Gemma latency on the six-image corpus
before changing thresholds or adding a dedicated lightweight detector.

## 2026-08-10 - Phone Corpus Geometry and Adjudication First-Loss Repair

### Why

A 41-image phone shadow run was safe but not useful: it wrote zero Coupons,
yet 40 sessions failed and only one produced a crop. The first loss was before
field extraction. Local OCR/control rectangles were replacing a larger measured
coupon surface, and Gemma could not reliably associate nine-character region
labels after the runtime reduced a 1080x2400 screenshot to 172x384.

### What Changed

- A coherent exact-field OCR cluster is only a search seed. It has no boundary
  provenance and cannot validate ownership by itself.
- Pixel surface measurement accepts a subtle white-on-light-gray side when the
  other measured edges and downstream ownership gates remain intact.
- Shared OCR spans merge only geometrically comparable proposals, preventing a
  small nested control from replacing an enclosing measured coupon region.
- Gemma proposal labels are deterministic short IDs (`R1` through `R12`), and
  the prompt lists required IDs without a copyable default JSON response.
- The role contract defines `COUPON` as a whole coupon surface or complete
  single-coupon detail bundle. Nested text, code, expiry, image, and button
  controls are `NON_COUPON`, even when they contain coupon-related content.
- Role-only classifications and parser failure messages are persisted as
  bounded diagnostics; no exact coupon text is logged or authorized.

### Evidence and Remaining Risk

Focused JVM tests pass for non-owning OCR seeds, subtle surface edges, nested
proposal separation, stable short labels, strict ID parsing, and whole-surface
prompt semantics. On the Moto G82, Room migration 13 to 14 and OCR sidecar tests
pass. The corrected detector measured the intended Kapiva region at normalized
`0.021,0.330-0.975,0.626`; Gemma completed real layout and crop-vision calls.
Before the final whole-surface role wording, it still promoted two nested
controls and left the enclosing region unknown. The final phone rerun was
interrupted by USB disconnection, so full connected/corpus evidence remains a
release-gate requirement. Automatic save gates remain closed.

## 2026-08-11 - Grid Continuity, Candidate Lane, and Gemma Schema Repair

### Why

The real 1080x2400 multi-card phone fixture exposed three independent first
losses after layout inference: unbounded final-row surface searches merged two
vertical cards, viewport-clipped cards were absent as exclusion zones, and a
valid Gemma `conf:100` response was rejected because the shared parser accepted
only fractional confidence. Four crop workers also competed for one model
runtime, and a terminal candidate failure could stop a chained lane.

### What Changed

- OCR/grid peers now bound an open-ended surface search using the preceding or
  following measured row pitch, preventing an internal lower card edge from
  replacing the current card boundary.
- Repeated measured rows and columns may infer only viewport-clipped
  `PARTIAL_TOP` and `PARTIAL_BOTTOM` exclusion zones. These derived zones have
  no boundary ownership and can never authorize extraction or persistence.
- Candidate crop verification runs in one per-session WorkManager lane. A
  terminal candidate outcome is persisted as candidate failure but completes
  the work item so later candidates still run; cancellation remains
  cancellation and transient model failures retain bounded retries.
- The shared vision parser normalizes valid percentage confidence in `(1,100]`
  to the canonical `[0,1]` range. Malformed responses persist a bounded schema
  reason without logging coupon text.
- A negative Gemma role still rejects ordinary measured or nested geometry,
  but cannot erase a complete candidate already corroborated by an isolated
  exact-field bundle and an independently validated visual boundary.

### Evidence and Remaining Risk

Focused JVM tests cover row-pitch bounds, non-owning grid partial inference,
single-row refusal, pixel boundaries, scene fusion, candidate worker policy,
and fractional/percentage confidence parsing. On the Moto G82, real Gemma
layout produced four separate complete surfaces at pixel rows `420-960` and
`960-1473`, plus two top and two bottom `PARTIAL_ONLY` zones; the prior
`conf:100` crop completed without retry and the next crop started. Full JVM
tests, debug assembly, and minified release assembly pass. CPU-only Gemma
latency remains high (about 49-65 seconds per crop and 112-151 seconds for the
multi-card layout), so automatic save gates remain closed pending the complete
device corpus and performance acceptance gate.

The registered phone fixtures then passed individually: the Swiggy grid in
313.9 seconds, Lenskart in 183.6 seconds, and Kapiva in 182.0 seconds. The final
single-detail runs also proved the negative-role correction: Lenskart retained
the independently proven bundle while nested surfaces remained failed or
rejected. The Swiggy pass preceded only that isolated-bundle adjudication
addition; focused tests prove ordinary non-coupon geometry remains rejected.

## 2026-08-11 - Foreground Intake Must Precede Shadow Inference

### Why

A gallery upload remained on `Extracting coupon data...` for more than ten
minutes on the Moto G82. Runtime logs and persisted sessions showed that the
same image started candidate SHADOW processing and then synchronous legacy
extraction. Several older layout and crop retries were already waiting on the
single Gemma runtime mutex, so the user-facing writer waited behind diagnostic
work. Gemma calls themselves completed; the first loss was orchestration and
queue ownership, not model installation or parsing.

### What Changed

- Non-authoritative intake now runs the foreground legacy writer before it
  schedules the same image for SHADOW comparison.
- Authoritative intake remains candidate-only and returns its durable session
  immediately; OFF remains legacy-only.
- SHADOW candidate work is constrained to device-idle, battery-safe execution.
  Authoritative candidate work keeps immediate scheduling.
- Scanner previews now transfer explicitly through the scanner back-stack
  entry's `SavedStateHandle`, and `CouponForm` consumes that parcelable value
  exactly once. The scanner resets only after the transfer. This survives
  route/viewmodel scoping differences and prevents the form from extracting
  the same image or creating a second candidate session.
- `CouponFormViewModel` no longer starts image extraction from its constructor.
  Coupon Form has one intake owner: its screen effect either loads an explicit
  scanner preview or starts URI extraction, never both. Constructor extraction
  previously raced ahead of the preview and was the hidden second writer.
- Extraction, ownership, OCR authority, validation, and persistence rules were
  not changed.

### Evidence and Remaining Risk

Focused JVM tests cover authoritative-only, legacy-only, downgraded-shadow
ordering, and the idle shadow scheduling policy. The connected phone contained
multiple pre-fix WorkManager requests; those requests must be cancelled or
allowed to finish once when installing the corrected build. CPU-only Gemma
latency is still material, but new SHADOW diagnostics can no longer enqueue
ahead of the foreground writer for the same upload.

## 2026-08-11 - Gallery Intake Is Single-Claim and Shadow Foreground Is Fast

### Why

A connected-device Gallery run still exceeded two minutes after shadow work
was moved behind the foreground writer. The foreground legacy preflight itself
could synchronously enter Gemma layout/ownership for about 152 seconds. After
the safe ownership rejection, mutable Compose effect keys fired again and the
ViewModel had already cleared its in-flight URI marker, so the same URI started
a second identical extraction. The first loss was request ownership plus an
incorrect foreground execution policy, not OCR, model installation, or the
candidate commit gate.

### What Changed

- Coupon Form now claims each URI once per ViewModel. Completion or failure
  does not release that claim, and the screen effect is keyed only to the input
  identity rather than processing/output state.
- The `LEGACY_THEN_SHADOW` foreground writer explicitly disables synchronous
  model assistance. It remains within quick OCR and local ownership logic.
- Suspected multi-card input in that fast lane fails closed and defers layout
  to the existing asynchronous, idle-constrained unique candidate work.
- OFF-mode legacy behavior and authoritative candidate behavior are unchanged.
  Crop ownership, exact-field OCR authority, validation, and zero-write
  rejection gates remain intact.

### Evidence and Remaining Risk

Focused JVM coverage proves one claim per URI and proves the shadow route
disables foreground model assistance. The candidate invariant checker guards
both policies and the fail-closed multi-card handoff. Device timing and the
absence of a second session remain release evidence for the independent Tester
phase; this implementation does not treat deferred SHADOW Gemma completion as
a foreground success condition.

## 2026-08-11 - Abandoned Legacy Sessions Reconcile Without Retrying Work

### Why

Two pre-fix `legacy-v1` sessions survived reinstall in `RUNNING` for roughly
32 minutes and 134 minutes. They no longer owned live work, but their persisted
state made runtime verification appear blocked. Reinstall correctly preserves
the Room database, so process-local cleanup or WorkManager cancellation cannot
repair these rows.

### What Changed

- Startup invokes a domain reconciliation use case after the first frame.
- One transactional Room update changes only `legacy-v1` rows that are still
  `RUNNING`, have no completion timestamp, and have an `updatedAt` older than
  the bounded ten-minute deadline.
- Reconciled rows become `FAILED` with failure code
  `LEGACY_SESSION_TIMEOUT`, stage `LEGACY_STALE_RECONCILED`, and a terminal
  timestamp. Repeated startup calls update zero rows.
- The transition does not read or mutate candidate rows, stage leases, crop or
  field evidence, Coupons, or WorkManager. It never retries extraction.

### Evidence and Remaining Risk

DAO coverage distinguishes stale legacy, fresh legacy, terminal legacy, and a
candidate lease-shaped session, proves idempotency, and compares Coupons before
and after. Use-case coverage proves typed parameters and deadline bounds. The
independent Tester must still install once and verify the two historical rows
transition exactly once while fresh runtime sessions remain unaffected.

## 2026-08-11 - Three Project-Scoped Delivery Agents Activated

### Why

The repository had orchestration gates and a specialist roster but no
executable project-scoped Planner, Developer, and Tester definitions. The main
thread could therefore perform or accept work without consistently separating
root-cause planning, implementation ownership, and independent release proof.

### What Changed

- Added project-scoped custom agents under `.codex/agents/`: a read-only
  Planner, workspace-writing Developer, and independent Tester whose writes are
  limited to generated build/test evidence.
- Activated the sequential `planner -> orchestrator acceptance -> developer ->
  tester` chain in `AGENTS.md` and the orchestration docs.
- Kept knowledge-base updates inside the Developer work item and made Tester
  verify them instead of creating a fourth Knowledge Agent.
- Added static framework validation for the agent files, sandbox boundaries,
  first-loss gates, rollout restrictions, and exact Tester decisions.
- Added a task-scoped commit gate: Planner defines the canonical subject,
  problem statement, and scope; Developer commits only explicitly staged task
  changes after its checks pass; Tester verifies the commit and tested tree.

### Quality, Evidence, and Remaining Risk

Quality is durable for repo workflow: the agents preserve candidate-first
ownership, OCR/VLM/validator authority, safe failure, closed auto-save gates,
dirty-worktree protection, and independent device/release evidence. This change
does not alter Android runtime behavior. Validation is
`python3 scripts/check_agent_framework.py` plus `git diff --check`; Android
builds are unnecessary for this agent/configuration-only update. Enforcement
still depends on the main orchestrator following root `AGENTS.md` and rejecting
incomplete handoffs.

Commit automation remains local-only. Broad staging, mixed user changes,
history rewriting, and pushing are excluded; an inseparable dirty-worktree
overlap blocks the commit instead of absorbing unrelated work.

### 2026-08-17 - Commit-Safe Evidence Contract Hardened

The three delivery roles now require orchestrator-sourced eight-field Product
Intake, a full pre-edit dirty identity, exact-commit Tester proof from an
orchestrator-provided clean worktree when primary dirt can affect checks, honest
MCP status/fallback reporting, explicit KB and postmortem decisions, and a
material-conflict blocker across all behavior-dependent work. The extraction
proof contract is scoped to extraction-derived Coupon mutations; accepted
product-owned manual create/edit, explicit user import, and migrations remain
valid unless they consume extraction-derived fields or the accepted packet
governs them. Existing extracted-field, repository, candidate, legacy, and
full-image guards remain mandatory.

Quality is durable for the repo workflow because the executable role TOMLs,
workflow, templates, scanner guide, root contract, and static validator carry
the same rules. Validation uses real TOML parsing plus semantic contract checks,
`python3 scripts/check_agent_framework.py`, an installed Python 3.11+ TOML
parse, and scoped `git diff --check`. Android runtime behavior is unchanged.

Postmortem:

- Incident/failure: the three-agent harness could accept incomplete intake,
  contaminated worktree evidence, or over-broad extraction rules.
- First loss: the orchestration-contract boundary omitted required provenance,
  dirty identity, exact-commit isolation, and scoped exemptions.
- Root cause: duplicated prose-only contracts had no real TOML parsing or
  semantic validation for the cross-role safeguards.
- Why previous process missed it: the validator looked for broad keywords and
  did not parse role/config TOML or assert the seven end-to-end rules.
- Prevention added: all role contracts, workflow/templates, scanner guidance,
  and the validator now carry and enforce the same safeguards.
- Remaining prevention gap: the orchestrator must still provide the clean
  exact-commit worktree and enforce honest `PARTIAL`/`BLOCKED` outcomes.

### 2026-08-17 - Extraction And Acceptance Contracts Centralized

- Date: 2026-08-17.
- Files changed: root/project-agent routing, three project role TOMLs,
  `docs/agents/extraction-architecture-contract.md`,
  `docs/agents/testing-acceptance-contract.md`, workflow/README, and the
  framework validator.
- Why: extraction architecture and acceptance inventories were repeated across
  executable roles, making each prompt oversized and allowing the copies to
  drift.
- What it solves: one repository document now owns detailed extraction truth
  and one owns detailed evidence/acceptance truth; roles retain concise
  mandatory enforcement and explicit references.
- How it works: root/workflow/README route to the canonical owners, and the
  validator real-parses role TOML, requires every role's canonical references,
  checks the owned contracts, and rejects selected copied inventories.
- How good it is: Durable for project-agent framework behavior; Android runtime
  and extraction behavior are unchanged.
- Remaining risk: prose can still drift outside the selected rejected
  inventories, so review and validator maintenance remain necessary when a
  canonical contract changes.
- Tests/evidence: framework validator, independent stdlib TOML parse, scoped and
  cached diff checks; no Gradle/device proof because this is framework-only.
- Follow-up: Tester must verify the exact commit from an orchestrator-provided
  clean worktree if primary dirt could affect proof.

Postmortem:

- Incident/failure: contributors faced drift-prone, oversized executable role
  contracts with repeated extraction and acceptance inventories.
- First loss: the framework contract-ownership boundary required repeated role
  prose instead of canonical repository documents.
- Root cause: detailed architecture and QA truth had no single enforced owner.
- Why previous process missed it: validation checked that repeated phrases were
  present but did not require canonical references or reject copied lists.
- Prevention added: two canonical contracts, routed role/workflow references,
  and semantic plus forbidden-duplication validator checks.
- Remaining prevention gap: selected forbidden snippets cannot detect every
  possible paraphrased duplicate; future contract edits still require review.

## 2026-08-11 - Candidate Review Mode Owns Gallery Intake End to End

### Why

The candidate pipeline could create durable sessions but Gallery immediately
navigated Home after session acceptance. SHADOW foreground extraction could
therefore fail safely while the candidate result remained disconnected from
the form. OCR grouping also entered the proposal set before image pixels had
proved a coupon surface, so Gemma had no trustworthy measured topology to
adjudicate.

### What Changed

- `AUTHORITATIVE_REVIEW_ONLY` is now the safe default and the destination for
  closed single/multi auto-save gates. SHADOW remains comparison-only.
- Generic bounded OCR groups are search seeds only. Candidate geometry comes
  from contour/fused detector bounds or four-edge pixel surface measurement;
  OCR-only groups and isolated field clusters cannot authorize ownership.
- Gemma layout remains an adjudicator over unresolved measured surfaces. Crop
  Gemma remains limited to visual states and contradictions, while OCR owns
  exact field values.
- Review-only verification persists `VALIDATED` or `REVIEW_REQUIRED`, exposes
  candidate-scoped field evidence, and performs zero Coupon writes.
- Coupon Form owns one session, observes a typed durable outcome with a bounded
  deadline, fills the form from the candidate crop/evidence, and uses the
  transactional idempotent review resolver only after the user presses Save.

### Evidence and Remaining Risk

Focused release-mode, coordinator, outcome, surface-boundary, finalizer, and
review-resolution tests pass with Java 17. Static invariants guard the default,
zero-write review boundary, measured-geometry rule, and form observation/save
contract. Full unit tests, debug assembly, and device evidence remain the
independent Tester gate; automatic single/multi writes remain closed.

### Presentation Safety Correction

Candidate presentation is also ownership-gated. The form opens only when one
coupon surface has accepted candidate-scoped OCR evidence for both STORE and
OFFER. Missing required evidence, multiple/partial coupon surfaces, or a
non-reviewable state shows a dedicated top-level review panel with the source
or crop and a reason; it never manufactures `Unknown Store` or `Coupon offer`
as extracted data and exposes no Save action. Accepted typed absence evidence
maps code/expiry states without inventing exact values: OCR can ground visible
`NO_CODE_NEEDED`, while VLM can ground visually verified absence.

Foreground waiting is bounded separately from the durable worker deadline.
After 15 seconds Coupon Form stops blocking, shows that processing continues
in the same session, and offers Back/Home without retrying or claiming the URI
again. Observation continues until the original 180-second deadline, whose
idempotent DAO transition terminalizes the session once. A unique delayed
WorkManager deadline job owns this fail-safe after the UI leaves or the process
is recreated. Layout and crop-verification workers re-read terminal session
state after model inference, so a late Gemma result cannot overwrite the
deadline failure or resume persistence.

### Production Activation Semantics

Existing installations can carry a SHADOW preference written under the retired
rollout semantics. The mode provider now owns a versioned, one-time migration:
an old or missing-version SHADOW value becomes
`AUTHORITATIVE_REVIEW_ONLY`, while explicit OFF remains OFF as the rollback
control. New installations also persist review-only plus the current semantics
version. Once that version is recorded, an explicitly selected future SHADOW
value remains SHADOW. `set()` writes mode and semantics version atomically, and
MainActivity invokes `current()` at startup so activation does not depend on a
test command, `run-as`, or the first upload.

## 2026-08-11 - Measured Surface Composition and Candidate-Scoped Review

### Why

Pixel detectors could report both a coupon's outer enclosure and an inner
details panel as peer coupon regions. Literal viewport-edge completeness also
allowed OCR quality to blur the difference between a clipped surface and an
unreadable complete surface. At crop extraction, parser and role-resolver
outputs could collapse too early, making blank overwrite and conflicting OCR
roles difficult to preserve safely.

### What Changed

- Added one generic surface-composition policy before scene-graph fusion. It
  classifies existing measured rectangles as outer surfaces, nested panels, or
  fragments without creating or expanding bounds.
- Completeness now comes only from measured enclosure geometry. Clipped or
  missing-edge surfaces remain partial/occluded exclusion zones; only complete
  measured outer CARD/MODAL candidates may reach Gemma adjudication.
- Added typed parser and role-resolver OCR proposals with a single arbitrator.
  Blank output cannot replace supported text, agreement selects one value, and
  conflicting supported values route to review. Accepted evidence retains its
  candidate crop span IDs and bounds.
- Added generic OFFER-role exclusions for expiry/status/code labels, CTA text,
  ratings, and chrome.
- Extended the existing Coupon Form review state to render each candidate crop,
  completeness/status, accepted fields, and reason independently. It adds no
  new route or persistence path and exposes the existing form/Save only for one
  candidate with supported STORE and OFFER evidence.
- Partial and nested diagnostic surfaces no longer count as peer ownership
  candidates. One complete outer coupon opens directly beside those exclusion
  zones. When several complete outer coupons exist, each supported item offers
  `Review this coupon`; selection maps only that persisted crop/evidence into
  the same form and preserves the existing session/candidate identity without
  rerunning OCR, Gemma, or intake.
- Review eligibility is derived only from typed candidate columns plus accepted
  crop-OCR evidence. `ownershipProofJson` remains diagnostic and cannot control
  form access or saving.

### Quality, Evidence, and Remaining Risk

Focused composition, scene-graph, field resolver, proposal arbitration, crop
evidence, and presentation tests pass with Java 17. The correction remains
brand-independent and keeps automatic single/multi writes closed. Full unit,
assembly, Android-test compilation, invariant, and device proof remain release
gates; detector quality may still increase review volume, but cannot authorize
a fragment, nested panel, or cross-candidate field write.

## 2026-08-12 - Baseline UX Restoration over Durable Candidate Sessions

### Why

Removing the established preview/review surfaces made authoritative processing
look like a no-op and encouraged entry points to navigate Home before a result
was inspectable. Reintroducing the old in-memory extraction screens would have
restored the appearance while reopening duplicate extraction and direct-write
paths.

### What Changed

- Restored the established Home, detail, manual entry, cards, Settings, and
  multi-coupon presentation while keeping candidate processing as the control
  plane.
- Added one presentation adapter over `CouponProcessingCoordinator.observe`.
  It maps typed session/candidate/evidence rows to processing, single preview,
  multi preview, review-required, or failed state.
- Candidate preview and selection retain `sessionId` plus persisted
  `candidateId`; they never rerun OCR/Gemma and never write through a
  repository. Accept/reject uses the existing transactional review use case.
- Both new-intake and reopened-session observation use the same 15-second
  foreground bound and 180-second durable deadline. At the final deadline the
  DAO transition runs first, then the form reads and maps the persisted state;
  it does not wait indefinitely on an in-flight predicate.
- Scanner, gallery, Smart Capture, PDF/share, and batch flows keep the created
  session identity. Smart Capture's obsolete direct-extraction method was
  removed, and batch retains one durable session per source image.
- Settings exposes one Gemma model section with installed/runtime health and an
  explicit health check. The debug enable switch is no longer product UI.
- Detail keeps user-facing verification status but no longer renders technical
  extraction diagnostics.
- Unrouted activity/XML and scanner coordinator compatibility artifacts were
  removed; the routed Compose multi-preview and its durable ViewModel remain.

### Quality and Remaining Risk

Main and unit-test Kotlin compilation, focused adapter tests, and the candidate
invariant pass with Java 17. Automatic candidate writes remain release-gated.
Full unit tests, debug assembly, and device navigation/extraction proof remain
the independent release gates for this work item.

## 2026-08-12 - Spatial Bundle Isolation Before Model Adjudication

Bounded OCR now produces deterministic spatial bundle seeds before candidate
ownership is decided. The seeds only constrain one existing pixel-boundary
search pass; they never become authoritative geometry. A measured parent that
contains more than one bundle is typed `MIXED`, retained as a diagnostic region,
and cannot be sent to or blessed by Gemma. Refined measured child surfaces can
still be classified/ranked by Gemma without coordinate mutation.

Crop OCR repeats the same pure boundary check before visual-state inference.
Multiple bundles route the candidate to durable review with
`MIXED_CANDIDATE_CROP`, retain the existing repeated-section count, and skip
crop Gemma. Bounded crop spans and diagnostic `RAW_CROP_OCR` are persisted
before that review transition; no parsed field proposal is accepted from the
mixed crop. Exact field ownership additionally requires store/offer anchors and
code/expiry spans to resolve to the same bundle. OCR output remains typed draft
evidence; the worker creates a `Coupon` only after automatic eligibility passes,
while explicit reviewed save remains the existing transactional, idempotent
commit boundary.

ML Kit remains primary OCR. Tesseract is now initialized only when a fallback
predicate actually requests it, its process-wide health gate allows one init
failure, and no per-image native initialization retry loop remains. The single
unavailable diagnostic includes the captured initialization cause.

When fast fusion has no trusted outer surface, unresolved non-mixed rectangles
with real pixel-boundary provenance are still sent to Gemma for role and
completeness classification. Mixed, OCR-only, near-full-image, and sentinel
regions remain excluded, and the model cannot alter supplied bounds.

No manual crop editor was added: the bounded automatic refinement produces
measured child candidates when pixel boundaries exist, and unresolved/mixed
regions remain visible for safe review rather than creating an unproven crop.
Real-device corpus proof is still required to quantify refinement success and
review volume.

## 2026-08-12 - Durable Revisioned Recovery and User-Owned Crops

Candidate sessions now keep a typed active layout revision and Home dismissal
timestamp. Retries advance the revision with one database compare-and-set;
candidate/work identities include that revision, snapshots show only active
candidates, and stale workers cannot verify or save. Automatic measured bounds
and explicit user crops have typed boundary-evidence rows rather than relying
on ownership JSON.

FAST layout now has one bounded original-resolution pixel retry when no trusted
owner exists. This REFINED pass reuses individual local seeds, remains subject
to bundle composition, and does not expand Gemma's authority: Gemma still only
classifies fixed eligible measured IDs and never supplies coordinates.

Unresolved topology is durable review rather than failure. Home observes
undismissed candidate sessions and exposes reopen, retry, crop and dismiss.
User crop creates a deterministic revision-linked child, supersedes the prior
active user child, records accepted `USER_CROP` boundary evidence, and reruns
the existing crop OCR and validation worker. It is forced into explicit review
even if automatic-write modes are later enabled.

Review saving uses one pure eligibility policy and rejects stale, failed,
partial, mixed, crop-less, boundary-unproven, evidence-less, or generic-field
candidates. Existing transaction/idempotency guards remain the only writer.
Focused migration, ownership, persistence, retry-policy and save-policy tests
pass locally; physical-device corpus proof remains required.

## 2026-08-13 - Home Coupon Lifecycle Buckets

Home now separates durable extraction sessions from committed coupons with
`IN_QUEUE`, `ACTIVE`, and `EXPIRED` tabs. A pure time-parameterized policy owns
the partition: `USED` always belongs to history; otherwise an expiry at or
before now belongs to history, and null/future expiry remains Active. Search,
store, category, value, expiry and sorting refine only the selected lifecycle
bucket. Home no longer offers contradictory Active/Expired filters; Expiring
Soon remains an Active refinement.

Active coupons can be marked used or deleted after confirmation. Used coupons
can be restored to Active status, but an elapsed date correctly keeps them in
Expired until its expiry is edited. Queue retry/crop/dismiss remains session
behavior and never calls Coupon deletion.

## 2026-08-13 - Production Pipeline Execution Audit and Remediation Plan

Static green unit/build checks were insufficient because they verified isolated
policies and compilation, not the installed, at-least-once execution chain under
process death, transient URI loss, concurrent workers, duplicate intents, or
partial Room writes. The read-only audit found first-loss categories at source
durability before acceptance, non-atomic layout snapshots, ambiguous/unbounded
stage claims, insufficient terminal commit CAS/revalidation, duplicated intake
and navigation owners, per-intent rather than per-item MIME handling, and weak
OCR/Gemma execution observability.

The proposed remediation is recorded at
`docs/superpowers/plans/2026-08-13-production-pipeline-execution-remediation.md`.
It keeps field authority unchanged, proposes additive schema-22 lease and stage
event control-plane tables, makes source/layout/commit boundaries atomic,
converges all intake adapters, and requires typed OCR/Gemma outcomes plus
crash/device-corpus proof. Each implementation slice still requires a fresh
Planner packet and orchestrator acceptance. No production or test code was
changed while recording this plan.

Remaining risk is high until the phased work and physical-device acceptance are
complete: current sessions may still strand or repeat expensive work, transient
sources can fail after acceptance, routing can duplicate or misclassify input,
and static tests cannot prove zero wrong/duplicate commits. Evidence for this
entry is the 2026-08-13 read-only startup/intake/control-plane trace covering
application startup, activity/navigation, all capture/share/PDF/batch adapters,
coordinator/session persistence, worker chains, migrations, work identities,
review presentation, and deadline behavior. Auto-save gates must remain closed.

## 2026-08-13 - Atomic Candidate Stage Ownership Phase 1

Candidate source, layout, and verification workers now claim durable schema-22
stage leases with typed contention, stale-recovery, terminal, invalid-state,
and attempt-exhausted outcomes. Attempts and outcomes no longer depend on
WorkManager counters; verification uses per-candidate revision identities with
`KEEP`.

Candidate commit requires an active-revision `VALIDATED -> COMMITTING`
compare-and-set and revalidates persisted ownership/evidence inside the Room
transaction that performs the database-backed merge and settles links/counts.
Deadline settlement refuses to race a live lease. No extraction heuristics,
OCR/Gemma behavior, UI, prompts, or release gates changed. Focused lease,
worker-policy, and commit-idempotency tests passed; full-suite/build/device
proof remains for independent Tester verification.

## 2026-08-13 - Durable Sources and Atomic Layout Snapshots Phase 2

Candidate intake now copies and normalizes source bytes into an atomic,
session-private app-owned artifact directory before publishing a processing session. The coordinator
persists typed original and normalized URIs together with the original-byte hash, dimensions, orientation and
timestamp evidence; staging failure therefore creates neither an `ACCEPTED`
session nor work, and insert failure releases only that session directory. The source worker
only validates the durable artifact and dispatches layout, so later URI-grant
revocation cannot strand extraction.

Layout computation and owner-token-specific crop staging remain outside Room, while revisioned global OCR spans,
candidates, boundary evidence, selection, counters, the completion marker and
lease event settle with a typed snapshot manifest in one owned transaction. Resume accepts only a typed
`LAYOUT_PERSISTED` or `LAYOUT_UNRESOLVED` marker whose candidate counts,
boundary evidence and crop files pass integrity checks. Partial uncommitted rows
are removed transactionally and their canonically contained crop files are deleted best effort before
recomputation; committed candidates and older revisions are preserved. OCR,
Gemma, geometry and UI policy were intentionally unchanged. Focused source,
snapshot-integrity and cleanup tests were added; independent full and device
verification remains required.

## 2026-08-13 - Boxed OCR and Measurable Visual Adjudication Phase 3

Candidate layout and crop extraction now consume one boxed OCR result per
attempt, so text and bounded spans share the same engine execution and identity.
Gemma layout and crop-field calls emit separate typed diagnostic events with
model identity, input artifact, outcome, latency, and bounded failure code;
those events remain observational and cannot advance control state or authorize
a Coupon write. Candidate geometry now requires a matching direct pixel
measurement object. Detector names or provenance strings alone cannot prove
ownership, including for foreground modals. Focused OCR, geometry, visual-state,
adjudication, and verification-worker tests pass. Auto-save release gates remain
closed; full-suite, build, and physical-device proof remain independent Tester
responsibilities.

## 2026-08-13 - Unified Durable Media Intake Phase 4

Gallery, camera, share, batch, and PDF media now share one application intake
contract. The contract resolves MIME per URI, persists image artifacts or
rendered PDF pages before navigation, and publishes typed ordered batch/items
in the existing uncommitted schema 22. A batch is claimed through one
transactional consumed-once transition, and each resulting processing session
links to its source item. Android intents have one interpreter; activity and
screen layers carry durable IDs and retain their existing presentation. No
extraction, Home, preferences security, startup, model, or release-gate policy
changed.

The Phase 4 durability review then closed three control-plane gaps. Initial
batch descriptors are inserted atomically with the STAGING parent, and staging
has a reclaimable token lease. Processing claims only READY work (or a partial
batch that still contains READY work); every link, failure, and settlement is
guarded by the same unexpired token, so an expired owner writes zero state.
Each intake item supplies a stable idempotency key to session creation, allowing
a crash after session creation but before item linking to recover the same
session. Unified PDF upload now preserves all rendered pages through the batch
handoff, and batch presentation retains each persisted item source type.
Direct prepared-candidate and first-page candidate adapters were removed. The
invariant checker now rejects their return. Focused intake/lease/migration tests
and Kotlin compilation passed; independent full and device proof remains.

Persisted batch load and processing now also recover an expired STAGING lease,
so process death does not require an in-memory caller to remember a separate
resume API. Recovery restages only nonterminal descriptors, then follows the
normal claim and stable item-key session submission. PDF expansion updates the
owned batch item count to the actual page-row count. A generated two-page PDF
and corrupt-PDF Android integration fixture now exercise the platform renderer;
the instrumentation APK compiles, while physical execution remains Tester work.
Obsolete SharedPreferences image handoff and unused direct intent/batch helpers
were removed to keep the external intent owner and durable orchestrator as the
only media ingress contract.

## 2026-08-13 - Transactional Review and Lifecycle Settlement Phase 5

Candidate review now accepts or rejects only the active, non-superseded
candidate in the current authoritative revision. Coupon linking, typed user
evidence, candidate settlement, and active-graph session counts share one Room
transaction. User crop replacement transactionally rejects both its source
parent and prior crop child, recomputes counts from the remaining active graph,
and never enables auto-save.

Candidate presentation carries diagnostic `sourceUri` separately from nullable
owned `cropUri`; neither preview nor Coupon construction falls back to the full
source when crop proof is absent. Deadlines are scheduled for every
authoritative mode, retry while a live stage lease exists, and only settle after
lease expiry; restart recovery does not enqueue a candidate already protected by
a live verification lease. A typed legacy compatibility boundary keeps
`RUNNING`/`EXTRACTED` readable while excluding all legacy rows from candidate
Home state. Home remains exactly In Queue, Active, and Expired, with mark-used,
restore, and delete actions unchanged. Schema, extraction, intake, startup,
preferences, models, and release gates were not changed.

The Phase 5 race review tightened those boundaries further. User-crop artifacts
are owner-unique, failed/superseded transactions delete their unreferenced file,
and concurrent different crop requests produce one typed winner. A durable
`SELECTED` current-revision recovery use case reconstructs unique verification
work after process death. Committed parents cannot be superseded.

Review accept now delegates to the shared candidate commit use case, including
persisted crop/ownership eligibility, a `COMMITTING` CAS, repository sanitation
checks, and current-revision session settlement. Reject owns the opposing
recoverable-to-REJECTED CAS, making accept versus reject mutually exclusive.
Absolute deadlines revoke even continuously live stage leases transactionally;
late owners therefore no-op. Candidate retry/dismiss and review/crop actions are
typed no-ops for legacy rows.
## 2026-08-13 - Phase 5 candidate recovery closure

- Candidate crop cleanup is revision-scoped under the app-owned `candidate_crops/<session>/r<revision>` root. Reconciliation compares files with typed candidate `cropArtifactUri` references and deletes only old unreferenced JPEGs after a grace period; it runs through Home recovery before verification reconstruction.
- Verification recovery now reconstructs current-revision `SELECTED` candidates and stale `EXTRACTING` candidates only when the crop is readable and no live candidate-verification lease exists. WorkManager's stable unique identity remains the enqueue idempotency boundary.
- Crop and candidate-review entry points return typed invalid or legacy-unsupported no-op outcomes. Legacy rows are not mutated.
- Review accept/reject ownership is resolved by candidate CAS inside the Room transaction. Failure injection proves claim, evidence, repository write, and final linkage roll back together with the Room-backed repository; replay commits exactly once.
## 2026-08-13 - Phase 6 secure startup containment

- Secure preferences no longer select plaintext storage based on emulator identity and never fall back to plaintext after encryption failure. A debug-only build flag exists but defaults to false.
- Secure-store initialization returns `AVAILABLE`, `RECOVERED_EMPTY`, or `UNAVAILABLE`. Corruption recovery deletes and recreates only the encrypted preference file, retries once, and leaves protected/model gates disabled. Plaintext legacy secrets are neither read nor migrated, and secret values are not logged.
- `AppStartupCoordinator` is the single-flight startup owner. Foundational subsystem failures propagate; optional notification, telemetry, retraining, device-tier, model-policy, candidate-mode, and URI-migration failures are isolated with narrow catches. Coroutine cancellation always propagates.
- Typed startup events feed a recoverable Home notice without changing Coupon, Room, extraction, intake, review, model-install, lifecycle, or rollout-gate contracts.
- Follow-up hardening distinguishes authenticated crypto/key/XML corruption from transient IO/security failures. Only recognized corruption quarantines the encrypted preference XML and recreates the Android Keystore alias; transient failures retain every file and return `UNAVAILABLE`. Every open performs a reserved encrypted write/read/remove health probe.
- Secure mutations return `SUCCESS`, `UNAVAILABLE`, or `REJECTED`; callers no longer mistake a dropped write for success. Authentication has no known default password and fails closed when unprovisioned or unavailable. API-key UI reads/writes use the secure manager and diagnostics never print credential prefixes.
- Startup event append is atomic. Required foundational startup completes synchronously before optional work is launched; optional exception containment is declared by each subsystem, while unexpected failures emit `FAILED_FATAL` and propagate.

### Final integration hardening

- Model import and download now persist downloaded/version/size/checksum in one secure-preference commit. A failed metadata commit rolls back the newly installed text-model directory and returns an error; delete reports incomplete instead of clearing caches or announcing success when secure metadata cannot be cleared.
- License acceptance and the Qwen cleaner setting advance UI state only after `SecureWriteResult.SUCCESS`. Validation-feedback capture is a gated boolean and defaults off whenever the encrypted store is unavailable.
- Destructive encrypted-store recovery is limited to AEAD authentication failure, permanently invalidated keys, and recognized XML/type corruption. Generic security-provider failures are unavailable, not corrupt. The encrypted preferences file must be successfully quarantined before the Android Keystore alias can be deleted; failed quarantine remains `RECOVERY_LOCKED` and preserves the alias.
- Offline retraining treats only the typed `RetrainingAvailabilityException` as an expected optional outage. Programming-state failures remain fatal and observable.
- Model installation now uses a shared mutation guard and owner-unique backup transaction. Downloads are completed in staging, the previous directory is renamed to backup only at commit, secure metadata is committed atomically, and any metadata failure removes the new directory and restores the prior one. Delete uses the same inverse transaction, so failed metadata clearing restores files and leaves runtime verification caches unchanged.
- Recovered encrypted preferences clear the canonical platform preference entry after quarantine and before key recreation. All gated-false values plus a recovery marker must commit atomically; commit failure becomes `RECOVERY_LOCKED`. Missing gated values ignore permissive caller defaults even in a healthy empty store.
- Gemma import and download now copy multi-gigabyte content into owner-unique staging outside the shared mutation guard; only the directory swap and metadata/marker commit are serialized. Gemma and text deletes are suspend APIs on `Dispatchers.IO`, with no `runBlocking` bridge. Backup cleanup failure is recorded as cleanup debt and reconciled on the next mutation; it cannot roll back or falsely fail an already authoritative swap-and-metadata commit.

## 2026-08-22: Token-Efficient Advisory Specialist Profiles

Date: 2026-08-22

Files changed: 18 read-only `.codex/agents/*.toml` specialist profiles,
`docs/agents/README.md`, `scripts/check_agent_framework.py`, and this record.

Why: specialist capabilities were documented but not selectable as repo agents,
so broad roles repeatedly rediscovered paths and spent tokens at assignment.

What it solves: the orchestrator can select bounded advisory specialists while
preserving Planner -> orchestrator acceptance -> Developer -> Tester. Developer
remains the sole writer and Tester remains the sole acceptance authority.

How it works: every profile is read-only, graph-first, defaults to four graph
calls and no subagents, reuses accepted evidence, and stops after entrypoint,
path, owner, risk, and proof gap are established. Descriptions carry supported
spawn recommendations: terra/medium for bounded navigation/UI/visual/dataset/
evidence/device/release work and sol/high for deeper engineering/audit work;
xhigh is reserved for Planner-marked HIGH/CRITICAL risk or a named proof gap.

How good it is: Durable for the repo-side control plane. Static validation
parses the full roster and enforces sandbox, authority, routing, graph-budget,
fallback, stopping, and concise-output invariants in every specialist profile.

Remaining risk: profiles are prompt contracts; Tester must still verify future
task evidence, and model routing effectiveness should be judged from real runs.

Tests/evidence: stdlib `tomllib` parse of every profile,
`python3 scripts/check_agent_framework.py`, and `git diff --check`.

Follow-up: measure specialist handoff relevance and graph-call/token use during
normal orchestration before changing budgets or routing.

## 2026-08-17 - Home processing truth separated from retained diagnostics

### Problem

Home treated every non-dismissed candidate session as live queue work. That
mixed historical SHADOW diagnostics and authoritative review/failure rows with
real processing, so retained evidence could produce a large and misleading
`In queue` count. Home also consumed a filtered coupon stream without exposing
that unsafe legacy artifacts were deliberately retained but hidden.

### Correction

- `ProcessingHomePolicy` is the single Home classification: only authoritative
  active statuses are live, authoritative review/failure statuses require
  action, and SHADOW/terminal/dismissed rows are hidden.
- Room exposes separate authoritative live and action-required flows. Home's
  queue count uses only the live flow; action-required sessions remain visible
  for recovery without pretending that they are running.
- Sessions older than 30 minutes that never obtained durable source identity
  are reconciled idempotently to a typed failure only when no live stage lease
  exists. Session, candidate, and diagnostic evidence is preserved.
- The repository emits one `CouponCollectionSnapshot` from one DAO emission,
  containing visible coupons and retained unsafe artifacts. Home counts the
  visible collection atomically and explains hidden unsafe rows inline.
- `HomeBannerPolicy` selects one global alert by severity: fatal startup,
  processing action required, then recoverable startup notice. Nonfatal alerts
  can be dismissed without mutating processing evidence.
- Model setup uses the same advisory decision. A higher-priority banner
  suppresses the large setup card; after that banner is dismissed or resolved,
  model setup may appear. This prevents stacked global advisories while the
  Settings toolbar action remains available.

### Scope and remaining risk

This is a Home/read-model correction only. Extraction, OCR, VLM, upload,
candidate commit, and navigation behavior are unchanged. Device UI validation
is still required after local build/test verification; this work does not by
itself enable authoritative auto-save gates.

## 2026-08-17 - Bounded SHADOW diagnostic retention

Historical SHADOW processing rows were intentionally preserved during the
candidate rollout, but an unbounded diagnostic set eventually inflated the
database and WorkManager evidence surface. Cleanup must never broaden into
authoritative sessions or saved coupons.

`ShadowSessionRetentionUseCase` now owns a narrow maintenance boundary:

- the target predicate is exactly `effectiveMode = SHADOW` plus at least one
  candidate;
- the newest 100 target sessions are retained;
- terminal rows must be older than 72 hours;
- nonterminal rows must be older than 30 minutes and have no unexpired active
  lease for the current layout revision;
- any selected-coupon link or artifact reference outside the SHADOW target set
  aborts the whole maintenance pass before deletion. Artifact ownership is a
  union of processing-session sources, candidate crops, saved `Coupon.imageUri`
  values, and intake `originalUri`/`durableUri` values;
- explicit session IDs are revalidated and child tables are deleted manually
  in one Room transaction; there is no schema or cascade change;
- source and crop artifacts are removed after the database transaction only
  through session-ID and canonical-path containment checks. References that
  remain after deletion are skipped.

The maintenance pass is an optional startup subsystem and is serialized by a
singleton mutex. Its safety abort is an expected optional startup outcome, so
cleanup refusal does not prevent the app from opening. Tests cover policy
boundaries, exact Room selection, child deletion, transaction rollback,
idempotency, shared-reference abort, and filesystem containment. Authoritative
processing and extraction semantics are unchanged.

The ongoing policy and the one-time operator purge are deliberately separate.
Automatic maintenance retains the newest 100. `purgeConfirmedTarget(...)` can
remove only a canonical sorted session-ID set bound to a SHA-256 identity. Both
the use case and the Room transaction reject additions, removals, or replacement
of any target; the transaction deletes the confirmed IDs rather than selecting
a fresh broad target. It also detaches any retained intake row whose `sessionId`
would otherwise dangle. A Hilt instrumentation harness is skipped unless the
destructive confirmation phrase, exact count, sorted IDs, and digest are all
supplied. It adds no production UI or generally callable admin route.

Tests exercise every manually deleted child table, a forced SQLite failure after
child deletion to prove transactional restoration, shared coupon/intake artifact
owners, identity drift, and concurrent replay. Artifact cleanup rechecks the same
complete owner union after commit, so a newly retained owner prevents file
removal even if it appeared after preflight.

The first device purge exposed one filesystem compatibility gap: historical
sources were flat `candidate_sources/<sessionId>-original` files, while the
current store releases `candidate_sources/<sessionId>/...` directories. Database
ownership was correct, but the legacy bytes remained. Source cleanup now accepts
the persisted source URIs and deletes only an exact safe session's current-layout
children or exact legacy `-original`/`-normalized` filenames beneath the canonical
`candidate_sources` root. Malformed identities, near matches, other directories,
and non-file URIs are refused. The complete artifact-owner union is still checked
before this cleanup. Extraction and source staging behavior are unchanged.
Retention cleanup uses the production UUID session-ID shape rather than the more
permissive staging identifier grammar, so `.`/`..` and dot-segment variants cannot
be cleanup owners. It also requires the canonical current-layout session root's
parent to be the canonical `candidate_sources` root, rejecting symlink escapes.

## 2026-08-17 - Manual foreground-modal upload first loss

A production-UI upload on Moto G82 session
`4b9b8b74-8eb5-4dff-82bf-8d5aebc1e08b` established a safe zero-write failure
for a foreground `UNI GOLDX CARD` modal over multiple voucher cards. Source
persistence and ML Kit OCR succeeded, including the modal's exact visible text,
but the bundled stage-one detector was a 792-byte placeholder and contour
detection was disabled. The remaining proposal was an oversized `CARD` surface
at `(46,903)-(813,2043)`, not the tighter foreground modal. Ownership remained
ambiguous, so no crop, crop OCR, field evidence, or Coupon write occurred.

Gemma did not execute. Its 3,136 MB runtime was installed and health-recorded as
`READY`, while the separate secure verifier flag was disabled. Settings exposed
the health state as Ready but no enable control. Treat installed, runtime-ready,
user-enabled, and policy-eligible as distinct typed state; telemetry must also
distinguish adjudication requested from inference started and completed.

Candidate OCR provenance had an independent revision-identity mismatch: all 11
stored references omitted `r0` (`<session>-global-N`), while persisted spans used
`<session>-r0-global-N`; zero references joined exactly. Proposal generation and
persistence must share one revision-aware span-ID factory and reject dangling
evidence references.

The scalable correction order is: restore a real generic proposal ensemble,
make Gemma's effective enable state visible and controllable, enforce exact
candidate-to-span identity, and prevent deadline work from overwriting terminal
review/recovery state. Preserve the observed fail-closed behavior and do not add
merchant-specific extraction branches. Full evidence is recorded in
`docs/testing/2026-08-17-manual-device-upload-report.md`.

## 2026-08-18 - Candidate-v3 foreground recovery contracts

The foreground-modal failure was corrected at shared boundaries, not by
recognizing merchant text. `candidate-v3` treats bundled detector placeholders
as typed unavailable assets, adds one independent pixel-only foreground-surface
proposal source, and permits one bounded original-resolution measurement only
after Gemma assigns a visual role to an existing stable proposal ID. Gemma
cannot create geometry or exact coupon fields.

Gemma's control plane is now tri-state (`ENABLED`, `DISABLED`, `UNAVAILABLE`)
with typed reasons shared by Settings and inference. Stage events distinguish a
gate decision from an inference result. OCR ownership references and persisted
global spans use one revision-scoped ID factory, and the layout transaction
rejects dangling joins. Deadline work also carries an expected revision,
mutates only active statuses, and is cancelled after session finalization.

Focused pixel, background-change metamorphic, typed-control, evidence-identity,
placeholder-asset, and Room deadline tests cover these invariants. Auto-save
gates remain closed. Physical-device replay of the exact foreground fixture is
still required before claiming extraction success or release readiness.

The initial foreground proposer exposed a generic nested-surface failure: a
weak outer top edge disappeared during aggressive interpolated downsampling,
while strong internal panel edges survived and won rectangle scoring. Preserve
enough pixel resolution for boundary evidence and use edge-preserving scaling;
do not compensate with merchant text. The exact foreground fixture and a
background-replacement metamorphic variant now assert the outer rectangle.
Post-adjudication measurement is non-expanding, and typed Gemma gate telemetry
records denied requests separately from inference starts.

The exact foreground fixture and its generic annotation are checked into
`app/src/test/resources/fixtures/`. The test loads only that classpath resource
and asserts its SHA-256, so local ignored screenshots are no longer hidden test
dependencies.

## 2026-08-19 - Candidate pre-durability recovery covers every rollout mode

Candidate sessions that failed before durable source identity could become
permanently active when their effective mode was `SHADOW`: the stale-session
reconciler admitted only authoritative modes, while SHADOW retention admitted
only sessions that already had candidates. Zero-candidate rows therefore fell
between both lifecycle policies, and their old WorkManager deliveries remained
queued.

Pre-durability reconciliation is now mode-agnostic for every `candidate-*`
pipeline version and runs as an optional startup subsystem. The existing
30-minute cutoff, missing-source-identity predicate, active-status restriction,
current-revision live-lease exclusion, and idempotent terminal update remain the
ownership boundary. No work is cancelled or deleted: a later worker delivery
observes the terminal session and is harmless. Focused Room tests cover stale
SHADOW reconciliation, idempotency, evidence preservation, durable SHADOW
preservation, and live-lease preservation; startup tests prove automatic
invocation. Extraction, candidate selection, OCR/VLM authority, and commit
behavior are unchanged.

The data-preserving device upgrade on Moto G82 reconciled all nine historical
candidate-v2 SHADOW rows that lacked durable source identity to
`FAILED/PRE_DURABILITY_SESSION_TIMEOUT`; zero active missing-durability rows
remained. Six old WorkManager deliveries were deliberately not cancelled or
deleted and remain harmless because their sessions are terminal.

A fresh physical-device baseline then used three exact repository fixtures
whose hashes were absent from every processing session and all six durable
intake artifacts: one coded single coupon, one no-code single coupon, and one
four-coupon image. Source persistence and full-image OCR succeeded for all
three, with zero Coupon writes. The shared first loss was geometry: the detector
asset was typed `PLACEHOLDER/ASSET_VALIDATION_FAILED`, no real fast proposal was
produced, and only the non-owning full-image sentinel remained. Gemma correctly
did not run because proposal-ID-only adjudication had no eligible outer surface
(`GEMMA_LAYOUT_GATE=NOT_REQUESTED`, diagnostic `NOT_STARTED`). All three ended
quickly in `REVIEW_REQUIRED/LAYOUT_UNRESOLVED` with no crop or field evidence.
This proves fail-closed safety but not useful extraction; restoring an actual
generic proposal source is still required before claiming pipeline readiness.
Evidence is under
`/private/tmp/coupon-temporary-corpus-20260819-2z61oD/` on the test host.

## 2026-08-19 - Pixel-owned surface proposals and bounded resolution retry

The three fresh baseline fixtures are useful OCR/field fixtures but are not
positive geometry fixtures: the AJIO and Myntra images are borderless white
canvases, and the four-coupon image has horizontal separators without directly
measurable left and right coupon sides. Their generic result is therefore a
typed `INSUFFICIENT_DIRECT_SIDE_SUPPORT` rejection, not manufactured ownership.

`VisualSurfaceProposalGenerator` now records typed per-seed rejection evidence.
OCR and detector bounds only seed a bounded pixel search; an accepted surface
must independently measure all four sides. Exact duplicate measurements merge
their OCR evidence and use a deterministic bounds-derived proposal ID. Tests
lock the three exact fixture hashes to safe rejection and prove a synthetic
four-sided surface remains positively detected independent of seed ordering.

The fast pass may perform exactly one original-resolution retry only when it
actually downscaled the source, no fused measured outer surface is eligible for
Gemma adjudication, and partial direct-side evidence suggests resolution loss.
Raw internal fragments do not suppress this one retry. Original-size
borderless/no-seed inputs, zero-side rejections, sentinels, and sessions with
another eligible surface skip it. Gemma remains proposal-ID-only and cannot
create or alter coordinates; the full-image sentinel remains non-owning.

The temporary physical-device harness now derives fixture hashes and minimum
candidate counts from the committed structural annotation manifest, executes
and archives the instrumentation feeder proof, records harness source digests,
and writes valid JSON arrays for empty database queries. An initial visual
inventory found three hashes absent from all 128 phone sessions, but two did
not contain a complete four-side outer coupon surface and were correctly
rejected as positive cases. They were replaced with fresh generic bounds
annotations for the YouTube single card, Amazon six-card grid, and dark
four-card grid used below; no image bytes were changed.

The corrected manifest-oracle replay at
`/private/tmp/coupon-temporary-corpus-20260819-NNWb20/` exercised three fresh
directly bounded real screenshots through production `ACTION_SEND`: a YouTube
single card, an Amazon six-card grid, and a four-card dark reward grid. All
three safely wrote zero Coupons, but all failed the structural oracle. The
one-shot original-resolution retry ran; the shared first loss moved to the
composition/fusion handoff. Direct four-side pixel measurements were being
reclassified as unsupported whenever full-image OCR did not form a coherent
field bundle. Complete measured fragments were then dropped before Gemma, so
no stable proposal ID reached visual-role adjudication.

Direct boundary measurement and OCR role coherence are now independent facts.
A complete, non-mixed surface with matching direct measurement retains its
boundary support even when its role remains `FRAGMENT`. Fusion keeps that
surface only as ambiguous and unvalidated, and Gemma may receive it only as a
complete, bounded measured fragment. A confident `COUPON` result can promote
the same immutable candidate ID/bounds/origins to `OUTER_SURFACE`; it cannot
change geometry or inject fields. Mixed, partial, nested, sentinel, and
OCR-only candidates remain ineligible. Directly pixel-measured foreground
surfaces are included in this rule only when their measurement bounds and
provenance match. Crop OCR, bundle validation, and save gates remain unchanged.

The post-fix APK was installed on the Moto G82 with `adb install -r`, preserving
the failed sessions. A same-session device rerun could not be executed through
the required production UI: Home displayed the attention count and hidden
unsafe-result count, but the attention banner/container was not clickable and
the only action was `Dismiss message`. No session list or semantic `Retry
layout` action was exposed. The UI dump is `/private/tmp/retry-home.xml`.
Do not substitute direct use-case, DAO, or database mutation for this missing
recovery path; physical-device proof of the new handoff remains pending.

## 2026-08-19 - Home recovery uses the durable processing queue

The recovery first loss was presentation, not extraction state: authoritative
live and action-required sessions were durable, but Home used only the live
list for the In queue count and the attention banner did not navigate to the
existing queue. Users therefore could not reach the existing retry, review, or
crop routes without an internal database or use-case shortcut.

Home now derives both candidate cards and the In queue count from one
action-first, session-ID-deduplicated list. The attention banner exposes a
semantic `View uploads` action that selects the existing In queue tab. A pure
policy maps active states to status-only cards, ready review sessions to
`Review` plus optional `Crop`, and unresolved review or failed sessions to
`Retry` plus optional `Crop`. Session-level `Dismiss` was removed so unresolved
work cannot disappear from its only recovery surface.

This is intentionally a presentation correction: it reuses the existing
candidate-session and user-crop routes and the existing retry use case. It adds
no screen, navigation contract, database state, worker, extraction branch, or
merchant-specific behavior. Focused unit tests cover queue/count identity and
the action policy; a Compose test covers `View uploads` and the rendered action
sets. Physical-device same-session retry and extraction evidence remain the
final proof gate.

The rebuilt arm64 APK was then installed with `adb install -r`; the phone's
installed `base.apk` SHA-256 exactly matched the locally tested artifact. The
Home Compose instrumentation suite passed all four focused tests on the Moto
G82, and the production `View uploads` action exposed the durable queue with
the expected Review/Retry/Crop policy and no session Dismiss action.

Visible-UI same-session retry proved two distinct pipeline outcomes. The dark
four-card fixture reached revision 1, ran Gemma layout and crop vision, and
persisted one complete validated crop plus crop-scoped OCR and field evidence.
The exact-text gate rejected Gemma's unsupported `CODE=PRESENT` visual state,
so the candidate remained `REVIEW_REQUIRED` and wrote no Coupon. This is safe,
but it detected only one of the four expected cards and therefore is not a
successful multi-card extraction result.

The Amazon six-card fixture reached revision 1 and allowed Gemma layout, but
the on-device call hit its bounded 150-second timeout. Fast geometry retained
the six complete cards plus partial edge/exclusion surfaces, all ambiguous and
unvalidated. The session returned to `REVIEW_REQUIRED/LAYOUT_UNRESOLVED` with
global OCR and boundary evidence but no crop, field evidence, or Coupon write.
This is correct fail-closed behavior; Gemma latency/reliability and generic
multi-card ownership remain unresolved production issues.

After the phone reconnected, the retained YouTube session was also retried
through the same visible queue. It reached revision 1, but the durable Gemma
gate denied execution with `HEALTH_CHECK_FAILED`; the layout diagnostic was
`NOT_STARTED` and runtime logging reported immediate `UNAVAILABLE`. This
occurred directly after the Amazon timeout. Fast geometry retained ambiguous
surfaces only, so the session safely returned to
`REVIEW_REQUIRED/LAYOUT_UNRESOLVED` with no crop, field evidence, or Coupon
write. A model timeout therefore leaves the next session unable to use Gemma;
runtime health recovery must be fixed and regression-tested before treating
sequential production uploads as reliable.

## 2026-08-19 - Gemma timeout recovery owns the shared engine lifecycle

The sequential Amazon/YouTube device run exposed a runtime ownership bug. A
bounded Gemma timeout cancelled and closed only the request session, persisted
generic `FAILED`, and left the shared MediaPipe engine cached behind a second
lock. The next request therefore failed its health gate immediately and never
attempted Gemma. Increasing timeouts or adding WorkManager retries would retain
the poisoned shared engine and would not solve this first loss.

Gemma runtime health now has a typed `RECOVERY_REQUIRED` state with a typed
timeout/cancellation incident at attempt zero. One coroutine mutex owns engine
creation, inference use, disposal, and recovery. A timed-out or cancelled
request disposes and nulls the shared engine under that mutex, records the
incident, and still fails that request without retry. The next enabled request
runs exactly one serialized 32x32 bounded health check on a fresh engine.
Concurrent callers coalesce behind the same check. Success restores `READY`
and allows normal inference; failure disposes the fresh engine and persists
typed `FAILED` or `INCOMPATIBLE_RUNTIME`. Disabled users, missing models, and
incompatible runtimes remain denied without recovery work.

Legacy persisted `FAILED` is reclassified only when its stored message exactly
matches the runtime's known timeout or cancellation formats. Unknown failures
remain failures. The inference gate, crop verifier, layout adjudicator,
telemetry reasons, and Settings text share the typed state. No timeout,
WorkManager, OCR, geometry, repository, or persistence policy changed. Fake
engine tests cover timeout/cancellation disposal, no same-request retry,
fresh-engine recovery, concurrent coalescing, failed recovery, and control
gating. Physical-device recovery proof is required after installing the
rebuilt APK.

That proof passed on the retained YouTube session. Before installation, the
phone contained the exact legacy record `FAILED / Gemma Vision layout timed
out after 150000ms`. The preserving-data build reclassified it to
`RECOVERY_REQUIRED / TIMEOUT / attempt=0` only when the user tapped Retry. One
fresh 32x32 health check completed in 19.684 seconds, persisted `READY`, and
cleared the incident keys. The same request then ran its normal layout once;
layout completed with valid JSON in 116.215 seconds and crop vision completed
in 48.365 seconds. No duplicate recovery check or same-request inference retry
occurred.

Gemma promoted one measured modal to a complete, validated, non-ambiguous
candidate and classified the other measured regions as non-coupon. Crop OCR
and field evidence were persisted. The visual expiry claim lacked crop OCR
support, so the authority gate correctly routed the candidate to Review and
wrote no Coupon. This proves runtime recovery and fail-closed field authority;
it does not claim that the underlying screenshot extraction is accurate enough
for automatic saving.

## 2026-08-19 - Repeated peer surfaces cannot collapse into a row owner

The dark four-card device fixture first failed before Gemma: downscaled visual
measurement accepted one rectangle spanning both cards in a row because their
outer top, bottom, left, and right edges formed a closed parent. The Amazon
fixture retained six rectangles because each bordered card independently
closed. Composition could not identify the dark parent as mixed when OCR
produced no bundle seeds, and the false measured parent suppressed the existing
original-resolution retry by remaining Gemma-eligible.

Visual surface generation now validates a measured parent for paired interior
edge bands before it can become ownership geometry. The pure repeated-peer
detector forms variable child windows from those pixel-supported gutters and
reuses the existing four-side detector for every child. It replaces the parent
only when at least two children independently close; otherwise composite
evidence suppresses the parent and leaves the layout unresolved. A typed
`COMPOSITE_INTERIOR_SPLIT` diagnostic can trigger the existing single
downscaled-to-original retry even when the false parent would otherwise be
Gemma-eligible. It does not use a fixed grid count, midpoint, color, merchant,
or OCR text. The proposed split axis must also be elongated relative to the
orthogonal axis; ordinary card-shaped surfaces therefore cannot be subdivided
by paired internal product-panel edges. OCR evidence inherited from a broad
seed is partitioned by each measured child's bounds so distinct children do
not merge again merely because their parent seed referenced both cards.

Focused tests characterize dark 2x2 peers as four deterministic surfaces,
preserve a six-surface light grid, retain one card with a single internal
divider or paired internal panels, preserve OCR-evidence separability through
scene fusion, and forbid ownership when only one peer closes. The full JVM
unit suite, debug build, Android-test compilation, pipeline invariant check,
and diff check pass.

The exact tested arm64 APK was installed on the Moto G82 and its installed
`base.apk` hash matched the local artifact. The production Gallery path was
used for both retained screenshots. The dark fixture's former row-wide owner
became two separate complete top-card candidates at `22,220..259,519` and
`280,220..517,519`; the lower clipped cards remained unsupported rather than
being invented. Both candidates completed crop-scoped Gemma verification,
ended `REVIEW_REQUIRED`, and wrote zero Coupons. The Amazon fixture preserved
exactly six complete card surfaces plus the existing modal/partial exclusion
zones; it no longer split internal product panels. Gemma recovered once after
the preceding timeout, then the Amazon layout call reached its typed
150-second timeout and safely ended `LAYOUT_UNRESOLVED` with zero crops and zero
Coupon writes. The pre/post Coupon table count remained four.

## 2026-08-19 - Edge topology requires direct evidence, not row extrapolation

The retained dark-grid and Amazon device sessions exposed proposal-stage
topology errors. A terminal grid row inherited a pitch-sized search window
that ended before the real fourth card edge. Stable row pitch also fabricated
top and bottom partial candidates without pixels proving a clipped surface.
The Amazon footer was proposed as a modal because the foreground detector used
the image-wide luminance average, allowing unrelated dark content to
impersonate local background dimming.

Terminal row search windows now remain open to the viewport; the existing
bounded per-seed radius still limits edge scanning. Four independently
measured sides remain complete. A partial exclusion is emitted only when
exactly three direct sides are measured and the missing side points through
the matching terminal viewport edge. It is typed `PARTIAL_CARD`, has no direct
measurement or boundary support, stays ownership-ambiguous, and is ineligible
for Gemma. Pitch-only partial synthesis was removed from both proposal passes.

Foreground modal geometry now requires four direct edges, corresponding local
inside/outside annular contrast on every side, and whole-interior contrast.
Halo sampling shares the edge detector's gradient-radius contract and is
scale-tested. When rectangles share three boundaries, an enclosing rectangle
is suppressed for the nearest independently closed fourth boundary, preventing
an outside control from extending modal ownership. No OCR, model-runtime,
Room, repository, crop, or save contract changed.

Focused JVM tests cover terminal search windows, four- and six-surface grids
without speculative partials, genuine three-side viewport exclusions,
non-edge three-side rejection, the tracked real modal, viewport-footer and
flat negatives, background metamorphism, and scale invariance. Physical-device
replay of the retained dark and Amazon images remains required before claiming
their production sessions corrected.

The first device replay after that change removed the Amazon modal and
pitch-derived partials, but exposed a separate boundary-selection loss. For
the bottom two cards, four-side scanning chose the much stronger Android
navigation edge at y=1188 instead of the nearest real card edge at y=1091.
The peer splitter then treated the card body and its expiry/CTA footer as two
cards. Both fragments legitimately contained OCR, so filtering empty text or
hard-coding a footer band would be incorrect.

Visual boundary selection now enumerates bounded edge bands outward from the
OCR seed envelope and evaluates enclosing rectangles in expansion-distance
order. The nearest rectangle with continuous four-side transitions and corner
agreement wins; edge strength breaks only equal-distance ties. A bounded
inward fallback handles OCR padding that slightly crosses a real border. This
keeps internal CTA edges inside the seed, selects the real card boundary before
a stronger distant viewport edge, and preserves three-side partial behavior
when no fourth side exists. Pure tests capture the traced Amazon coordinates,
all four directions, non-qualifying near rectangles, missing sides, OCR
overshoot, and the stronger distant-nav case. Device replay of the rebuilt APK
is still the final proof gate.

The first rebuilt-device retry then failed before proposal generation because
an OCR seed touched the top and right viewport boundaries. The inward fallback
started its two-pixel gradient sample at x=width and y=0, so pixel access left
the bitmap. The layout engine contained the exception and produced a safe
full-image sentinel with zero Coupon writes, but the intended surfaces and
Gemma adjudication were unavailable. All outward and inward scan coordinates
now share the detector's gradient-radius envelope and clamp both seed starts
and search limits before reading pixels. Tests cover seeds touching each of
the four viewport edges and a tiny search window; both return typed no-surface
results instead of throwing. This changes only pixel-boundary safety and does
not weaken candidate ownership or save gates.

The corrected APK was installed on the Moto G82 and replayed through visible
app controls. The Amazon session then produced exactly six complete measured
cards, with the bottom pair ending at the real y=1090 card edge rather than the
stronger y=1188 navigation edge; no modal, speculative partial, footer child,
or sentinel remained. Gemma layout ran and reached its typed 150-second
timeout, so all six remained non-owning and zero Coupons were written.

An unchanged dark-grid fixture was then sent through Android `ACTION_SEND`.
Gemma returned valid layout JSON, but the result retained only the bottom-left
card as a coupon, classified the two right cards as non-coupons, created an
overlapping foreground-modal/non-coupon region, and omitted the top-left card.
The retained card completed crop creation and ended review-required; the
session wrote zero Coupons. This is a separate foreground proposal / scene
fusion / visual-role adjudication defect. The scan-envelope fix is proven for
its Amazon failure but the broader dark-grid release gate remains blocked and
requires a new Planner-owned root-cause packet rather than a fixture-specific
role override.

## 2026-08-19 - Repeated OCR structure seeds the full surface envelope

The dark-grid first loss occurred before Gemma: lexical OCR segmentation
discarded a card body when noisy text no longer matched coupon words, and the
remaining body-only seeds omitted their CTA continuations. Pixel refinement
then had no structural reason to reject internally closed body/footer
rectangles. A visually unrelated internal rectangle also passed the modal
detector because annular means were sampled with image-wide strides; on a
narrow halo this could be only one row and was not robust evidence.

Legacy lexical OCR segmentation remains unchanged. A separate geometry-only
component API now feeds a pure structural seed generator. It recognizes
repeated multi-span peers, attaches a nearby continuation only when it has one
unambiguous owner, and emits both a padded pixel-search seed and the unpadded
full structural envelope. Text content and input order do not affect these
seeds. The existing consolidation and deduplication preserve that envelope,
and a four-side pixel measurement is accepted only when it encloses it. OCR
still supplies evidence rather than candidate geometry or field authority.

Foreground halo proof now uses scale-normalized tiles, bounds-relative luma
sampling, per-side positive-support and dispersion gates, and a perimeter
support gate. The old image-wide sampling alias and mean-only acceptance are
removed. No fusion, Gemma, runtime, crop, repository, or save policy changed.
Focused JVM evidence covers legacy compatibility, text/order invariance,
unique and ambiguous continuation ownership, chrome and degenerate rejection,
internal-versus-outer closure, thin halos, scale/background metamorphism, the
tracked genuine modal, and the exact retained screenshots: the dark fixture
produces four complete measured cards and no modal, while Amazon remains six.
Physical-device replay and the full build gates remain required before release
status changes.

The first device replay of that build used the exact retained dark fixture and
reached ML Kit OCR plus Gemma layout. A WAL-aware terminal snapshot showed four
safe, zero-write candidates and no false modal, but three candidates still used
internal rectangles. The remaining first loss was fusion: the structural
envelope was enforced during pixel measurement but discarded from the emitted
proposal, allowing a higher-confidence legacy internal rectangle in the same
cluster to replace the structural outer measurement. `RegionProposal` now
retains the envelope and fusion excludes replacement geometry that does not
contain it. A focused regression proves a stronger internal rectangle cannot
replace the measured outer surface. This follow-up has not yet been installed
or replayed on device.

## 2026-08-22 - Rough-layout Gemma budget follows its bounded schema

Device evidence: A clean rough-layout request completed in 83 seconds but
returned malformed strict-schema JSON; a grid request timed out at the fixed
150-second deadline with the former 1280-token budget. The strict contract has
at most eight compact seed rows, so rough layout uses a 48-token schema envelope
and 48 tokens per seed (432 output tokens); prompt and visual tokens are counted
separately inside the fixed engine context. One direct JSON object or one object inside
an otherwise-empty `json`/plain fence is accepted; prose, trailing content,
multiple objects, and malformed fences remain rejected. Semantic and geometry
checks stay strict, and typed malformed telemetry exposes only stable code,
envelope, byte count, and stage, never raw output or coupon text.

## 2026-08-22 - Gemma context capacity is separate from output completion

MediaPipe's 1536-token engine capacity is no longer treated as a per-request
output budget. The native session measures real prompt tokens with
`sizeInTokens`, reserves 256 bounded visual tokens, and admits only requests
whose prompt, visual, and schema output fit. JSON roles stream and cancel after
one complete direct/fenced envelope or their output cap; health stays bounded
and non-JSON. Overflow, output-limit, truncation, and missing SDK capability are
typed content-free failures. Timeouts, retry policy, parsers, and zero-write
safe failure are unchanged. Gradle/device proof remains pending.

Moto replay found the next native first loss: calling
`sizeInTokens(streamedText)` inside `ProgressListener.run` was re-entrant and
its exception crossed JNI as `SIGABRT`. The callback is now non-throwing and
contains no native/session calls; it only accumulates chunks, records structural
JSON/done state, and signals. The generation thread owns cancellation, waits for
Future settlement, tokenizes the final accumulated response exactly once, and
then applies the typed output limit. No character approximation or retry was
added.

Measured-layout v2 now reserves 48 output tokens for its fixed JSON envelope
plus 64 per bounded proposal row. One proposal receives 112 rather than the old
64; twelve receive 816, still below the fixed context after the visual
allowance. Typed diagnostics and AIDL transport include only code, request kind,
prompt/output/max-output token counts, and context capacity. No prompt, response,
or coupon content is logged, and extraction/save behavior is unchanged.

## 2026-08-20 - Hard Gemma deadlines require a disposable model process

Date: 2026-08-20

Files changed: Gemma vision runtime gateway/service/protocol, application
process startup policy, Android manifest, candidate deadline/cancellation
settlement, focused tests.

Why: A real layout request entered MediaPipe on the Moto G82 but could remain
inside native setup, image enqueue, generation, cancellation, session close, or
engine close. The old timeout bounded only `Future.get(timeout)`. Synchronous
cleanup could itself block before the timeout reached the worker, leaving the
layout lease live and the session non-actionable long after the product
deadline.

What it solves: Native Gemma ownership now lives only in a private bound
`:gemma` process. The main process supplies a request-scoped, read-only image
artifact over `ParcelFileDescriptor`, owns the full bind-to-response deadline,
and atomically settles one request. Timeout or cancellation unbinds and kills
the same-UID model process, deletes the artifact, records typed runtime
recovery, and rejects late callbacks by request ID plus process generation.
The scheduled product deadline atomically revokes live stage leases rather
than waiting for their ten-minute expiry or a separate thirty-minute cap.
Layout-worker cancellation settles its owned event and exposes a recoverable
session in `NonCancellable` before rethrowing.

How it works: One serialized executor in the remote service owns the MediaPipe
engine and every native phase. The public `GemmaVisionRuntime` API and candidate
pipeline remain unchanged. A Gemma timeout still returns the already-fused fast
proposal set to the layout engine; it cannot authorize fields, alter bounds, or
write a Coupon. Phase telemetry contains request/stage/process state only and
never coupon text.

How good it is: Good. The untrusted non-cancellable boundary is now disposable,
request settlement is idempotent, and durable session settlement no longer
depends on cooperative native cancellation. Focused JVM tests cover one-time
settlement, stale-generation/late callbacks, artifact sizing, process startup
policy, runtime health classification, and deadline lease revocation.

Remaining risk: A physical-device run must still prove the remote process can
load the installed Gemma bundle, that timeout kills only `:gemma`, that the next
health check starts a fresh generation, and that the exact retained screenshot
preserves four fast candidates with zero Coupon writes. Binder death during
each native phase is locally fail-closed but awaits device fault-injection
evidence.

Tests/evidence: Focused Java 17 runtime, request-settlement, deadline, and lease
tests passed. The full JVM unit suite, debug APK assembly, Android-test Kotlin
compilation, candidate invariant checker, merged-manifest process check, and
`git diff --check` also passed. Physical-device behavior remains unverified.

Follow-up: Tester must independently verify the exact worktree and physical
device behavior. Automatic save gates remain closed.

## 2026-08-20 - Full-surface closure and serialized candidate deadlines

Date: 2026-08-20

Files changed: visual surface geometry and composition policy, candidate stage
lease/deadline coordination, layout/candidate/recovery/user-crop scheduling,
focused tests, extraction function map, and postmortem.

Why: A four-edge internal body/footer divider could be mistaken for the full
coupon surface because its outer rails continued beyond the selected closing
edge. Candidate verification also used independent WorkManager jobs plus an
intake-scheduled 180-second session mutation, so a slow member could terminate
unrelated candidates and late diagnostics could outlive ownership.

What it solves: Pure pixel closure evidence now distinguishes `FULL_SURFACE`
from `RECTANGLE_ONLY`; only full closure can supply direct owning measurement.
Candidate verification is one deterministic durable chain per session,
revision and pipeline version, while candidate-specific leases and commit
idempotency remain intact. Layout, candidate-attempt and sequence watchdogs are
attempt/generation scoped. Sequence identity is a monotonic token in the
existing durable stage-event ledger rather than a remaining-candidate count.
Deadline expiry reconciles session terminal state atomically with lease, event,
and candidate failure; stale watchdogs and late owners cannot mutate state or
diagnostics. Foreground timeout is non-mutating.

How good it is: Focused JVM tests cover exact retained fixture geometry,
internal-versus-outer closure, deterministic candidate ordering, same-session
serialization, stale deadline generations, sequence generations, and
simultaneous two-session late-write isolation. Main and unit-test Kotlin
compilation pass. Full build gates and independent Tester/device evidence are
still pending at this entry.

Remaining risk: WorkManager and Room behavior must still be proven in the full
suite and on a physical device with the retained corpus. The automatic-save
gates remain closed.

Tests/evidence: Focused Java 17 geometry and worker/deadline suites passed.
Codebase-memory-mcp was available and confirmed the detector call paths and the
previous independent candidate-worker fan-out.

Follow-up closure: Complete same-plane peer regions with any positive-area
overlap now lose boundary validation with typed `PEER_BOUNDARY_OVERLAP`; edge
touching remains valid and a positively proven foreground modal may overlap its
background. Selected geometry is isolated before padding against every
compatible exclusion, and a crop is not created when zero intersection cannot
be preserved. Verification-sequence generations now fingerprint the revision
and ordered remaining candidate IDs: an unchanged set reuses its durable token
and `KEEP` deadline, while a changed same-count set advances the token. Crop
field verification observes the shared Gemma recovery gate; the first timeout
routes to review with `RECOVERY_REQUIRED` and siblings skip rather than each
attempting engine recovery. The accepted recovery owner remains an explicit
later layout retry or new session.

Focused evidence: Peer-overlap/edge/modal/padding policy tests, sequence-token
replacement and stale-deadline tests, and field-timeout sibling-gate tests pass
under Java 17. Full gates and independent Tester evidence remain required.

Device follow-up: `ownershipRejectionReason` is now a hard precondition at the
Gemma adjudication boundary. A visual `COUPON` or foreground-modal result cannot
change the type, rank, composition, ownership flags, or reason of a rejected
region. Because the single post-adjudication measured refinement can change
bounds, the final region list runs peer-overlap invalidation again before layout
persistence. This closes the observed re-promotion path without changing
prompts, OCR, thresholds, workers, persistence, or UI.

Detector follow-up: OCR padding is no longer treated as row/column topology.
Structural evidence cores define peer barriers while their open gaps remain
searchable; the padded seed only bounds pixel scanning. Core-backed selection
ranks valid enclosing rectangles against the structural core, while legacy
null-core selection retains seed-relative behavior. A shared pixel-only side
support contract now requires overall and both shoulder segments on every side
after a proportional corner inset. This rejects center-heavy button/footer
dividers without rejecting rounded outer rails. The retained dark grid resolves
four disjoint outer cards and the retained Amazon grid resolves all six cards in
the focused 49-test structural corpus. Device evidence and automatic-save gates
remain unchanged.

Review-presentation follow-up: Candidate review eligibility is now distinct
from final save eligibility. A current, complete, non-mixed CARD/MODAL with a
durable crop, accepted current-revision boundary evidence, unambiguous validated
ownership, coherent positive-area typed candidate/crop bounds, and accepted
nonblank raw crop OCR can open an editable draft even when a required semantic
field is missing or contradictory. Positive typed source dimensions are mandatory,
and the crop must contain the owned candidate while remaining inside that source. The
draft contains only unconflicted accepted crop-owned values; a conflicting offer is blank. Final
commit still re-runs the complete store/offer/code/expiry bundle gate through
`ResolveCandidateReviewUseCase` and `CommitProcessingCandidateUseCase`, and user
repairs are persisted as `USER` evidence with no invented OCR span references.
Automatic-save policy and repository mutation paths are unchanged.

Gemma health-deadline follow-up: Runtime health now separates native engine
preparation from response generation. Cold checks prepare once under the
130-second engine budget and only then start a fresh 30-second READY-response
deadline; warm checks reuse the prepared gateway. Recovery performs exactly one
admitted endpoint reset/preparation and one inference. Preparation failure
starts no inference, and the private probe records one terminal health result
without an outer duplicate failure write or retry. This changes health
orchestration only; model backend, prompts, extraction, workers, UI, and schema
remain unchanged. Focused runtime tests cover warm, cold, recovery, and
prepare-failure paths; device timing evidence remains pending.

User-crop presentation follow-up: An authoritative candidate session that is
durably `REVIEW_REQUIRED` or `FAILED`, retains a source URI and positive source
dimensions, and has no proven complete active CARD/MODAL boundary now exposes
the existing `Select coupon area` recovery action on its session review panel.
The action is derived only from the persisted session and current-revision
candidate graph, and carries the exact session ID plus layout revision into the
existing user-crop screen. A stale revision is shown as stale and cannot submit.
No proposal, Gemma, OCR, worker, schema, repository, or Coupon-save behavior
changed. Focused presentation and route tests cover sentinel recovery, durable
source requirements, and exact revision routing; device UI evidence remains
pending.

Repeated-grid ownership follow-up: complete pixel-measured enclosure is now a
geometry fact independent of OCR role quality. Weak OCR leaves a complete
measured CARD/MODAL review-required instead of misclassifying it as a fragment
or `PARTIAL_ONLY`; only typed viewport-edge `PARTIAL_CARD` rows with
`PARTIAL_TOP` or `PARTIAL_BOTTOM` remain partial exclusions. One pure generic
role policy can corroborate an existing crop only when the candidate has a
direct `FULL_SURFACE` closure, a similar nonoverlapping row/column peer, and
candidate-local OFFER plus redemption structure. The policy changes only
`visualRoleSupported`: it creates no bounds, provenance, OCR values, or Coupon
fields. Product/image grids without local redemption structure remain
unsupported, and clipped bottom peers remain exclusion-only.

Gemma layout follow-up: adjudication now uses strict compact versioned
`layout-adjudication-v2` ID-only rows and rejects wrong versions, missing or
duplicate IDs, geometry, exact fields, and extra keys. The measured
completeness survives visual labels unchanged. Layout runtime preparation runs
first under the existing engine-preparation deadline; only the subsequent
generation consumes the existing layout-response deadline. No confidence
threshold, response timeout, model coordinate path, crop OCR authority,
repository rule, schema, or automatic-save gate changed.

User-crop correction: recovery is offered and accepted only after the durable
source lifecycle has original and normalized URIs plus a content hash. The
screen reads the normalized artifact. Stale revision errors survive slider
updates, and only typed `CREATED` or `EXISTING` results navigate; `INVALID`,
`SUPERSEDED`, and `LEGACY_UNSUPPORTED` remain visible without submission.
Focused Java 17 tests cover the ViewModel result matrix, pre-durability
rejection, geometric/role separation, review-versus-partial selection,
reordered grid peers, candidate-local evidence, overlap/full-closure negatives,
bottom-partial exclusion, and strict v2 parsing. Device corpus evidence remains
pending and automatic-save gates remain closed.

Captured-grid closure follow-up: repeated-grid role corroboration now records
`compositeGridSupported` only for an exact direct `FULL_SURFACE` measurement in
a consistent nonoverlapping peer lattice whose own OCR contains a generic
promotion and redemption-specific cue. It can validate the measured crop
without inventing another detector origin; `boundaryOrigins` remains
`VISUAL_SURFACE`. `Buy`, `Shop`, and `View` alone do not authorize. A pixel-only
edge-chrome viewport and bounded scan tolerance retain both clipped bottom peers
as `PARTIAL_BOTTOM` exclusions. Exact captured OCR spans validate six complete
grid crops and reject the bottom product tile. Typed MediaPipe early JSON
cancellation remains unavailable because resolved 0.10.27 streaming classes
are Java 21 bytecode and the app requires Java 17; no reflection bridge,
timeout, or automatic-save change was introduced. Device proof remains pending.

Exact-device topology correction: the captured fast proposal set also contains
two near-identical third-row-left measurements, `(46,1476)-(496,1936)` and
`(60,1476)-(496,1936)`. Repeated-grid topology now collapses only same-type
measurements with IoU at least 0.90, propagates the local composite-role result
to every unchanged member, and still rejects any positive overlap remaining
between distinct topology surfaces. This prevents detector jitter from
invalidating a valid lattice without broadening ownership overlap tolerance.

Second-device topology follow-up: session evidence contained viewport
`0-278-1080-2340`, broad partial parent `(46,276)-(1016,1386)`, six intended
cells plus the third-row jitter duplicate, shortened bottom-right rectangle
`(580,2030)-(1016,2323)`, and a bottom-left rejected seed
`(101,1836)-(462,2353)` with left/right/top support. A pure
`RepeatedGridTopologyPolicy` now runs before role/fusion. It normalizes only
high-IoU same-cell measurements, chooses a strictly dominant nonoverlapping
component, derives bottom clipping from column peer pitch/height and the pixel
viewport, retains the rejected seed only as a non-owning clipped exclusion, and
suppresses the broad partial parent only when it contains multiple positively
measured core children. The exact regression yields six complete composite
candidates and two `PARTIAL_BOTTOM` exclusions; no Gemma, field, schema,
repository, UI, timeout, or automatic-save behavior changed.

Measured-rejection correction: the live bottom-left rejection is
`INVALID_MEASURED_BOUNDS` with LEFT/RIGHT/TOP/BOTTOM. The record preserves
source-scaled side positions, but invalid TOP/BOTTOM never define the exclusion.
Topology requires measured LEFT/RIGHT rails, a directly measured right partial
for row top, local OCR below that top, and peer/viewport proof; it then uses
LEFT/right-peer-TOP/RIGHT plus `viewport.bottom`. The seed is never retained
geometry, overlap with complete core is rejected, and other reasons or missing
rails remain blocked.

Topology identity safety follow-up: IoU alone cannot prove that two highly
overlapping complete surfaces are detector jitter. Same-cell normalization now
requires shared non-empty candidate-local OCR evidence and deterministic
complete-link agreement across every member. Disjoint-evidence surfaces remain
separate and untrusted, and an A-B-C overlap chain cannot collapse when A and C
do not meet the same-cell identity contract. The exact device jitter pair shares
its evidence and still normalizes to one unchanged canonical measurement.

Gemma field preflight follow-up: each session/revision verification lane now
prepends one durable leased `GEMMA_FIELD_PREFLIGHT` worker. The first acquired
delivery calls `prepareSessionInference()` once and settles the
existing lease/event as typed `GEMMA_ALLOWED`, `GEMMA_BLOCKED`, or
`GEMMA_FAILED_SAFE`; terminal replay is passive. Candidate siblings retain the
non-recovering `gate()` check. The session preparation coalesces one existing
engine prepare plus 32x32 health probe in the current process, closing the gap
where persisted READY survived process death but the native endpoint did not.
Its exact budget is prepare plus health-response timeout plus existing grace.
Enabled `READY` or `RECOVERY_REQUIRED` state may prepare. An enabled, installed
`NOT_TESTED` runtime performs exactly one mutex-coalesced non-recovery health
probe so a fresh installation can establish readiness. Failed, incompatible,
missing, and disabled states remain typed zero-preparation denials. Ordinary
inference gates remain passive, and preflight performs no candidate field or
Coupon mutation.

Left-bottom exclusion correction: invalid rejection top `1833` is never used.
An inferred left exclusion requires a directly measured downgraded right
partial to supply row top, measured left/right rails, an aligned dominant left
column, candidate-local OCR below row top, viewport clipping, and zero core
overlap. The result is exclusion-only with no direct measurement, provenance,
role, ownership, crop, verification, or save authority.

Gemma admission/deadline correction: the single native engine now admits every
prepare/infer lifecycle before artifact creation, endpoint ownership,
`activeFailure`, or response timing begins. Telemetry separates queue wait from
native response time. Recovery endpoint reset occurs inside its admitted
prepare and cannot kill an active inference; explicit health invalidation keeps
its intentional immediate shutdown behavior. Sequence expiry defers with zero mutation when the
current candidate attempt lease is live; typed stale/no-remaining/applied
results remain passive WorkManager success. Timeout constants, work identities,
schema, extraction authority, UI, and automatic-save gates are unchanged.

Reviewed-candidate absence correction: an ownership-safe review draft still
fails the unchanged final save policy when a blank code or expiry remains
`UNKNOWN`. Coupon Form now exposes review-only confirmations for
`NO_CODE_NEEDED`, code `NOT_VISIBLE`, and expiry `NOT_VISIBLE` through the
existing form extension slot. A typed review-save command applies those states
only after the candidate review contract passes, and the existing reviewed
transaction persists matching `USER` evidence rather than generic
`NOT_PROVIDED`. Ordinary add/edit blanks remain unknown. Invalid review saves
stay editable and show an actionable message beside Save; no schema,
auto-save, extraction, or repository-authority rule changed.

Expiry, role, deadline, and duplicate-intake correction: the earlier review
expiry checkbox was removed because expiry is optional and absence must not be
fabricated as user or VLM field evidence. Absolute owned crop-OCR dates remain
accepted; relative days require reliable EXIF or MediaStore capture evidence,
weak relative metadata routes to review, and relative hours are not converted.
When deterministic field roles are ambiguous, crop Gemma selects immutable
candidate-local OCR span IDs only; exact values and evidence are projected from
the persisted spans. A visual PRESENT expiry with no OCR match receives exactly
one alternate crop OCR pass and one re-adjudication. Native inference admission
renews the candidate lease and replaces the queue deadline with an inference
deadline. Duplicate unresolved intake reuses the existing session by content
hash, pipeline version, and effective mode, while Home dedupes presentation
without deleting history. Automatic-save gates remain closed; the six-coupon
physical-device proof is still required.

Tester-blocker closure: alternate expiry recovery can no longer retain the
first visual `PRESENT` result when its one OCR retry is blank, unbounded,
failed, or still lacks an owned expiry. Those outcomes are typed review; only a
valid alternate snapshot receives one re-adjudication. Candidate crop span IDs
are now immutable content identities over normalized text and crop bounds,
namespaced by primary/alternate pass with deterministic duplicate suffixes.
The exact rows are persisted before Gemma; identical retries are idempotent and
drift creates new IDs without overwrite. Home `In queue` now counts only
deduplicated LIVE sessions. REVIEW_REQUIRED/FAILED sessions remain reachable
through the existing attention banner, which switches the existing candidate
list to a `Needs attention` mode without changing the three tabs or queue count.

Verification scheduling and final ownership closure: repeated or concurrent
recovery calls now serialize WorkManager inspection and enqueue, skip candidates
with active stable verification tags, and append `fresh preflight -> missing
candidates` on the existing session/revision lane before awaiting enqueue
completion. The sequence deadline is still derived from all remaining
candidates. A relaxed WorkManager test double must return completed tag-query
and enqueue futures; otherwise coroutine tests appear to hang even though the
production scheduler is correctly awaiting durability.

Final geometry now distinguishes inset content-viewport edges from true source
edges and requires explicit direct `FULL_SURFACE` closure for completeness.
Repeated-row agreement can open a bounded original-resolution remeasurement
window only for materially inset/crossed-evidence targets; it cannot copy peer
bounds and accepts only a fresh full-surface measurement containing local
evidence. Candidate extraction also forbids an accepted offer from consuming
the exact resolved code: candidate-local Gemma span roles may separate them,
otherwise the result is typed review. No automatic-save gate was opened.

Physical repeated-grid follow-up: a `FULL_SURFACE` result alone did not repair
PUMA because original-resolution retry moved the internal rectangle only a few
pixels while leaving it materially inset from the measured Bombay row peer.
Peer-inconsistency retry now succeeds only when the fresh measurement both owns
the required evidence and resolves the triggering vertical inset. Missing,
invalid, or still-inset results explicitly clear boundary support and become
unresolved review geometry; the original truncated complete candidate is never
retained. Bombay/KAPIVA field-Gemma timeout and overlap reviews remain unchanged
safe failures.

Bounded Gemma layout-recovery correction: proposal-ID classification remains
the primary VLM path only when deterministic vision has already measured a
complete outer surface. Missing closure, fragments, mixed parents, sentinel-only
results, and unrepresentable topology now select a distinct full-image rough
seed contract. Classification and recovery share one durable
`LAYOUT_FULL_IMAGE_GEMMA` reservation per session/layout revision; its first
stage event immutably records the request kind and `maxAttempts=1` makes process
death consume the allowance. Rough normalized coordinates are mapped through
the exact inference transform and may flow only into an original-resolution
pixel boundary scan. Returned candidates carry `VISUAL_SURFACE` direct
measurement and full-closure evidence, never `GEMMA_LAYOUT` provenance. Flat,
near-full, duplicate, composite, malformed, or unrefinable seeds remain visible
review/user-crop cases with zero Coupon writes. Existing legacy coordinate
parsers and pre-save verification remain compatibility-only and cannot enter
candidate-first commit proof.

Gemma confidence authority correction: proposal and rough-seed response
confidence remains recorded for diagnostics, but no longer lowers or raises
boundary confidence, ownership, modal promotion, candidate selection, or save
eligibility. Categorical visual role may corroborate a direct pixel measurement;
the measured closure and configured deterministic boundary threshold remain the
trust inputs. Focused routing, strict-parser, transform, geometry, lease,
adjudication, invariant, and compilation checks cover this boundary. The
41-original physical-device corpus remains a separate final acceptance gate and
must not be represented as completed by local tests.

Crop semantic authority closure: crop OCR span IDs now include session,
candidate, layout revision, source-crop bounds, pass, normalized text/bounds,
and deterministic duplicate identity. Field Gemma may return only categorical
states and exact supplied span IDs; unknown, duplicated, prefix-collision,
cross-candidate, and multi-role IDs reject the response. Model-returned exact
text is always a contract violation, even if it happens to match OCR, and model
numeric confidence is telemetry only. Primary and bounded alternate OCR passes
persist the same canonical identities before projection. Contaminated or
multi-bundle crops stop before field inference. Expiry authority is centralized:
absolute crop-OCR dates and reliable-timestamp relative days are supported;
relative hours produce `RELATIVE_HOURS_UNSUPPORTED`, a null date, durable
review, and zero commit.

## 2026-08-22: Candidate Lifecycle And Extraction-Policy Closure

Files changed:

- `CandidateStageLeaseCoordinator.kt` and its Room regression test.
- Layout worker, scheduler, proposal engine, and Gemma adjudicator admission plumbing.
- Rough-seed surface refinement and its authority regression.
- Candidate field-label parser, field arbitration, expiry resolution, and visual disposition policies.
- Their focused unit tests and the candidate invariant checker.

Why:

- A failed lease/event settlement could return a passive result while committing mutations made earlier in the same Room transaction.
- The layout deadline started before queued Gemma inference was actually admitted.
- Rough Gemma seeds could lend CARD/MODAL/foreground role to later pixel measurements.
- Field confidence and tolerant compact parsing could affect control state, while store and offer shared one generic shortest-value arbitration rule.

What it solves:

- Lease, event, and owned mutations now roll back together whenever final settlement fails.
- Runtime admission renews the owned layout lease and atomically replaces its WorkManager deadline with the bounded response deadline.
- Rough seeds remain search windows only; recovered pixel surfaces start as non-foreground CARD proposals without copied role or model confidence.
- The active compact field-label contract requires the exact typed state/visibility/span-role schema; confidence is numeric diagnostic metadata only.
- Expiry signals have typed NONE/ABSOLUTE/RELATIVE/CONFLICTING states, and STORE versus OFFER use separate arbitration priorities.
- Visual semantic review is typed separately from retryable model/schema execution failure.

How it works:

- A private settlement rejection aborts `withTransaction` and is converted to the existing nullable/boolean passive API only after rollback.
- `VisionRequestOptions.onAdmitted` is the sole layout inference-start callback. The worker uses it to renew the lease and replace the deadline.
- Deterministic pixel closure remains the only geometry authority after rough recovery.

How good it is:

Durable for the covered lifecycle and policy boundaries. It follows the candidate-first authority contract without schema migration, merchant branches, timeout tuning, or automatic-save changes.

Remaining risk:

- Candidate OCR/VLM evidence replacement remains the next sequential integration and was intentionally not edited here.
- The dirty primary worktree prevents exact-commit proof, and physical-device corpus proof remains pending.

Tests/evidence:

- Focused Java 17 unit suite covering lease rollback, scheduler/adjudicator admission, rough recovery, parser consumer, arbitration, expiry, and typed failure policy passed.
- Candidate invariant and repository diff checks are required after this entry.

Follow-up:

- Implement atomic replacement of candidate-owned OCR/VLM evidence inside the owned verification stage, then run independent Tester exact-tree and device evidence.

Postmortem:

- Incident/failure: current-stage mutations and time budgets could outlive their durable ownership proof, while diagnostic model output could leak into candidate authority.
- First loss: owned stage settlement and runtime inference admission were not the atomic lifecycle boundaries used by persistence and deadlines.
- Root cause: passive return paths committed Room work, deadlines used enqueue/preparation time, and shared tolerant policies blurred diagnostic versus authoritative inputs.
- Why previous process missed it: tests covered successful settlement and inference response, but not failed final settlement, queued admission, or categorical leakage from rough seeds.
- Prevention added: rollback regressions, runtime-admission callback tests, non-owning seed checks, exact parser schema, typed signal/disposition policies, and static invariants.
- Remaining prevention gap: exact committed-tree/device corpus proof remains outstanding.

## 2026-08-22: Retry-Safe Candidate Evidence Closure

Candidate crop analysis no longer publishes OCR spans through an `onOcrReady`
callback. It returns the exact bounded span references, and the verification
worker replaces candidate OCR spans plus only extraction-owned `OCR` and
`VLM_VISUAL_STATE` rows inside `CandidateStageLeaseCoordinator.completeOwned`.
Retry A-to-B replacement, stale-VLM removal, candidate transition, and optional
commit therefore share the lease settlement transaction; USER evidence is
preserved. Retryable/failed analysis and lost settlement publish no evidence.

The commit boundary now compares exact store, offer, code, expiry values and
typed states against one current accepted crop bundle and its current span IDs.
Counts no longer authorize mutation. Grounded visual expiry absence is typed as
`EXPIRY/NOT_VISIBLE`; UNKNOWN expiry cannot auto-save. User review atomically
supersedes accepted extraction rows and inserts USER evidence, including expiry,
without deleting diagnostic history.

Focused Room, worker, policy, and commit tests cover A-to-B replacement, stale
VLM removal, USER preservation, rollback, failed-analysis zero writes, exact
mismatch rejection, grounded NOT_VISIBLE acceptance, UNKNOWN review routing,
and reviewed-evidence supersession. Physical-device corpus proof remains a
separate release gate.

## 2026-08-22: Gemma Health Deadline Policy Closure

The cold-process preflight correctly prepared and admitted one 32x32 health
probe, but the probe still used an independent 30-second response timeout while
ordinary field Gemma inference used the centralized 130-second
`VisionRuntimePolicy` budget. On a healthy slower device, health could fail
before an ordinary request would time out and then safely block the entire
candidate field lane.

`GemmaVisionRuntime` now receives the ordinary `VisionRuntimePolicy` and uses
its `fieldLabelResponseTimeoutMs` for normal inference, health, and recovery
probe response deadlines. The preflight lease is derived from the same policy
value plus the existing engine-prepare bound and handoff/persistence grace, so
lease expiry cannot precede the admitted health response budget. Admission
timing, one bounded attempt, typed recovery/failure, passive candidate gates,
zero writes, and no retry/bypass behavior remain unchanged.

Focused tests capture a policy above 30 seconds but within the ordinary budget
without sleeping, prove the runtime passes it to the health request, and prove
the preflight lease includes the same response budget. Physical-device timing
remains Tester's separate acceptance evidence.

## 2026-08-22: Permission-Aware GitHub Delivery Contract

Date: 2026-08-22

Files changed: root project-agent guidance, Planner/Developer/Tester TOMLs,
agent workflow/README/testing contract, product/evidence/QA/PR templates, the
new GitHub delivery contract and persisted product spec, and the framework
validator.

Why: the project-agent lifecycle had strong local exact-commit proof but no
durable owner for product-spec risk, branch/base planning, publication
permission, PR/CI/review proof, merge permission, or post-merge verification.

What it solves: future tasks can remain safely local or advance through
separate pre-publication, publication, PR/CI/review, merge, and post-merge gates
without treating credentials, implementation approval, green CI, or review
approval as permission for the next mutation.

How it works: `docs/agents/github-delivery-contract.md` is the canonical owner.
MEDIUM/HIGH/CRITICAL and publication-bound tasks persist product intent. Planner
defines branch/base/PR/CI/review/merge/rollback proof; Developer owns the local
commit and may publish only after pre-publication Tester READY plus exact
publication authorization; merge requires a later exact PR/CI/review READY and
separate authorization; Tester then verifies post-merge identity. Branches are
preserved and force/history/bypass operations remain prohibited by default.

How good it is: Durable for the repository control plane because the canonical
contract is routed through all three executable roles, workflow, templates,
testing contract, root guidance, and static semantic validation. It does not
claim live GitHub policy or remote execution proof.

Remaining risk: the first authorized publication must discover and verify the
actual remote, branch protection, required checks, reviewer policy, and merge
configuration. Static local validation cannot prove those external facts.

Tests/evidence: `python3 scripts/check_agent_framework.py`, independent stdlib
TOML parsing, `git diff --check`, exact staged manifest/diff review, and cached
diff checks. Gradle, device, fetch, push, PR, CI, review, merge, and post-merge
evidence are out of scope for this framework-only local task.

Follow-up: Tester independently verifies the exact local commit in the
pre-publication phase. Any later publication begins as a separately authorized
delivery phase using the persisted spec and exact commit.

Postmortem:

- Incident/failure: the project workflow stopped at local commit verification
  and offered no permission-aware path to GitHub delivery.
- First loss: the orchestration boundary did not persist product intent by risk
  or distinguish local implementation, publication, merge, and cleanup
  authority.
- Root cause: commit integrity was centralized earlier, but branch, PR, CI,
  review, merge, and post-merge ownership remained unspecified.
- Why previous process missed it: validation ended at the local exact-commit
  gate and therefore never asserted external phase identities or separate
  authorization records.
- Prevention added: one canonical GitHub delivery contract, risk-based product
  spec, three Tester phases, separate publication/merge/cleanup permissions,
  orchestrator lifecycle ledger, PR template, and semantic validator coverage.
- Remaining prevention gap: repository-host policy can drift independently;
  every real publication must obtain current read-only policy evidence and stop
  when it conflicts with the accepted delivery packet.

## 2026-08-22: Original Corpus Uses the Production Share Boundary

The original screenshot-corpus runner previously installed an Android test APK,
published fixtures through an exported temporary test receiver/provider, and
then launched the app. That proved downstream processing, but the first upload
boundary was test-only and therefore could not prove the production debug app's
real share-intent ingestion path.

The runner now builds and installs only the production debug APK. For each
hash-pinned laptop fixture it records the host SHA-256, copies the bytes through
ADB into the production package with `run-as`, verifies the package-private
device SHA-256, exposes the file through the app's existing non-exported
FileProvider, and launches the real MainActivity with `ACTION_SEND`. Session,
database, runtime, Gemma, candidate, field-bundle, and oracle evidence remain
unchanged. Release provenance explicitly records that no test APK is required;
instrumented runners continue to require and verify their test APK identity.

The temporary androidTest receiver/provider/contract/feeder files were not
removed because the independent metamorphic and temporary end-to-end runners
still consume them. No production Kotlin or extraction behavior changed.

Focused Python and shell tests protect the production-provider route and reject
stale test-APK identity in production-only reports. Physical-device execution
from an exact clean task commit remains required for release proof; the strict
provenance gate intentionally rejects the current dirty shared worktree.

## 2026-08-22: Foreground Shares Submit Before Navigation

A single-image `ACTION_SEND` was durably staged by the external-intent owner,
but the owner returned only a batch ID. Creation of the processing session was
deferred until Scanner navigation composed and consumed that batch. A second
foreground share could therefore be accepted by Android yet fail to create its
own hash-correlated session when the current scanner/review navigation state did
not run the expected effect.

The existing singleton `CouponExternalIntentOwner` now owns the complete
authoritative single-item external delivery boundary in an application-scoped
`SupervisorJob`: immediately copy the mutable Android Intent into an immutable
delivery descriptor, stage the source, submit the durable intake item to the
shared processing coordinator, and return a typed authoritative session ID.
`MainActivity.onCreate` and `onNewIntent` submit through that owner and only
observe its independent result; destroying or cancelling presentation cannot
cancel source staging or session submission. An authoritative result navigates
directly to its durable session. Navigation is presentation only and can no
longer decide whether the session exists. Android recreation may replay the
launch Intent because coordinator source-hash and intake idempotency reuse the
existing session rather than creating a second Coupon truth. Operational
failures become typed results and are logged at the application owner boundary,
so they remain diagnosable even when no Activity observer survives.

Non-authoritative effective modes leave the staged item READY and retain the
existing Scanner-owned SHADOW-plus-legacy-writer fallback.
Multi-item and expanded PDF batches retain their existing batch presentation
and are not eagerly claimed by this foreground single-item correction. Gallery,
camera, scanner, share, batch, and PDF still converge through the same durable
media-intake/coordinator contracts. Extraction, OCR, Gemma, candidate ownership,
and save policy are unchanged.

Focused tests reproduce delivery A, foreground delivery B, and replay B: A and
B reach distinct prepared inputs, while both B deliveries resolve the same
coordinator-owned session. They also cover the non-authoritative fallback and
multi-item deferral, presentation cancellation, and typed staging failure.

Postmortem:

- Incident: a foreground share could be accepted without producing a visible
  processing session.
- First loss: session submission depended on Scanner composition after intake
  staging.
- Root cause: durable ingress ownership and navigation ownership were split.
- Prevention: the typed application-scoped external-intent owner now settles
  single-item ingress independently before presentation observes a navigation
  result; replay idempotency remains at the durable coordinator boundary.
- Remaining proof: exact-clean-tree physical-device A then B and B replay
  evidence remains a Tester release gate.

## 2026-08-22: Gemma Generation Budgets Follow Request Schemas

A physical-device multi-card run admitted rough-layout Gemma but timed out after
153.4 seconds while the native engine used the same 1536-token context for every
vision task. The safe full-image sentinel and zero-write result were correct,
but layout recovery had no compact request-specific generation contract.

Vision requests now carry typed budgets for health, measured classification,
rough layout, and field-span labeling through the runtime, AIDL service, and
native engine. Because MediaPipe defines `maxTokens` as total input plus output,
each budget reserves bounded image/prompt context and adds only the maximum
strict-schema response allowance. The engine is recreated only when that bound
changes. Timeouts, admission, deterministic geometry refinement, OCR authority,
and review-only save policy are unchanged. Focused tests pass; the retained
multi-card screenshot still requires fresh Moto proof under the exact APK.

## 2026-08-22: Layout Session Reaches Cold Gemma Preflight

Device replay proved the installed `NOT_TESTED` admission fix was not reached
by layout because proposal resolution called the adjudicator's passive
inference gate, while the durable field-preflight worker is scheduled only
after layout. `CandidateLayoutProposalEngine` now invokes one explicit
adjudicator layout-session preflight before route reservation. It can establish
runtime readiness once or return the existing typed safe fallback. Ordinary
inference gates, workers, timeouts, geometry, and save policy are unchanged.

## 2026-08-22: Field Gemma Uses One Typed Private Schema Boundary

A device run reached a validated candidate crop and completed field Gemma, but
the response was rejected as malformed without a stable schema category. At the
same time, the model adapter logged exact crop OCR anchors. The active field
prompt now defines one exact 12-key span-ID-only schema with explicit JSON
types, and the candidate verifier uses a strict parser entry point whose failure
codes contain no response or OCR content. Exact OCR-anchor logging was removed.
Retry state and durable stage settlement retain the typed visual failure reason
instead of reducing it to a generic pending-retry marker. OCR remains the sole
exact-value authority; geometry, expiry rules, rollout, timeouts, and save gates
are unchanged. Fresh exact-APK device proof remains required.

## 2026-08-22: Field Schema Safety Does Not Require Prompt Bloat

The first strict field-label correction repeated the same response rules in
several sentences. With maximum retained OCR anchors, that pushed the request
beyond the previously successful 1,136-character multimodal prompt envelope
and added avoidable work to an already slow phone inference. The field prompt
now states the identical 12 keys, JSON types, enum domains, role mapping,
diagnostic-only confidence, supplied-ID constraint, and no-text/no-coordinate/
no-extra-key rules once in a compact form. A model test constructs the maximum
retained anchor payload and enforces the measured envelope. Parser strictness,
generation budgets, timeouts, retry behavior, geometry, OCR authority, and save
policy are unchanged. Fresh exact-APK device latency remains required.

## 2026-08-24: Field Gemma Uses Request-Local OCR Aliases

Device and source review found that field labeling still transported long
durable OCR evidence IDs through the compact prompt. Character bounding could
cut a structured row and the model response had no explicit request-local
identity boundary. Field requests now assign deterministic visual-order
`S1..Sn` aliases, retain only complete structured rows, and restore validated
aliases to durable candidate OCR IDs before projection and persistence.
Unknown, malformed, duplicate, and cross-role aliases route to review with zero
Coupon writes. The bounded request records explicit overflow metadata; an
overflowed request can verify only when store, offer, and every present code or
expiry role resolve from transmitted aliases; crop-OCR-grounded code or expiry
requires the same role even when the model reports `NOT_VISIBLE`, which is also
recorded as a deterministic contradiction. Missing required roles route to
`VLM_ROLE_REQUEST_OVERFLOW_UNRESOLVED` review. Field generation budget counts
transmitted aliases, and telemetry contains only prompt length and alias count.

The same review also found that a field timeout marked the shared Gemma runtime
`RECOVERY_REQUIRED` but asked WorkManager to retry immediately. The verifier now
emits `VLM_TIMEOUT_RECOVERY_REQUIRED` as terminal review disposition for that
attempt. Timeout values, image sizing, OCR authority, geometry, Room, rollout,
and save eligibility remain unchanged. Focused JVM proof passes; fresh exact-APK
device proof remains required.

## 2026-08-24: Field Response Framing Is One Shared Contract

Device evidence showed a conforming 12-key field object wrapped in an
otherwise-empty `json` fence. Streaming recognized the fence but returned it,
then strict field parsing rejected it as non-direct JSON. One shared strict
envelope normalizer now owns both boundaries. Direct objects and otherwise-
empty `json` or unlabeled fences canonicalize to one direct object with typed
framing metadata; prose, suffixes, multiple objects, malformed syntax, and
unsupported fences remain typed content-free failures. Native completion waits
for done before acceptance so trailing content cannot be hidden. Prompts,
models, timeouts, retries, OCR authority, geometry, and save gates are
unchanged. Focused JVM streaming-to-parser proof passes; fresh Moto proof is
still required.

Tester follow-up proved `org.json` alone was not a strict syntax boundary: it
accepted unquoted and single-quoted keys. The shared normalizer now validates a
single root object with a small strict recursive-descent grammar before any
`JSONObject` construction. It rejects lenient separators/comments/commas,
invalid strings and escapes, non-JSON numbers, control characters, and
duplicate keys with content-free `SYNTAX_INVALID` evidence.
The grammar uses explicit ASCII decimal/hex checks rather than Unicode digit
helpers and enforces conservative 16 KiB input and 64-level nesting limits.

## 2026-08-24: Exhausted Candidate Vision Attempts Remain Reviewable

- **Files changed:** candidate worker settlement policy, session finalizer,
  candidate verification worker, durable claim telemetry, and focused tests.
- **Why:** a Moto field-label run exhausted three typed malformed attempts and
  safely wrote zero Coupons, but terminalized the owned candidate/session as
  failed instead of keeping the crop available for review.
- **What it solves:** transient visual failures retry exactly twice and the
  third attempt settles `REVIEW_REQUIRED`; a later exhausted-claim delivery is
  idempotent and cannot overwrite committed peers or hide an unresolved crop.
- **How it works:** one finalizer Room transaction preserves the last typed
  rejection reason, reconciles only settled current-revision peers, and keeps
  all authoritative rollout modes zero-write on the recovery path. Shadow
  remains diagnostic-only and `OFF` fails safely.
- **How good it is:** Durable at the source/Room boundary. Focused policy,
  finalizer, worker, lease, idempotency, peer-pending, committed-preservation,
  and zero-write tests pass.
- **Remaining risk:** exact rebuilt APK device replay has not yet shown the
  final `SUCCESS_REVIEW` lease and visible review recovery on the Moto.
- **Tests/evidence:** focused Java 17 unit tests for
  `CandidateWorkerExecutionPolicyTest`, `CandidateSessionFinalizerTest`,
  `CandidateSessionFinalizerTransactionTest`,
  `CandidateVerificationWorkerMixedCropTest`, and
  `CandidateStageLeaseCoordinatorTest`.
- **Follow-up:** install the exact tested APK and inspect session, candidate,
  lease, evidence, Coupon rows, and Home/review presentation after a bounded
  physical-device failure.

## 2026-08-24: Field Roles Use a Generated Exact Alias Allowlist

- **Why:** device field inference passed completion, strict framing, and schema,
  then failed at role restoration because the returned alias was not an exact
  member of the seven aliases transmitted from 27 crop OCR spans.
- **Correction:** each bounded request now emits an `ALIASES` allowlist generated
  from its transmitted request-local rows. The field prompt requires one exact,
  individual quoted alias per role item; no trimming, joining, splitting,
  case-folding, or repair is accepted.
- **Safe failure:** malformed, unknown, and duplicate/cross-role aliases remain
  separate zero-write review reasons. Malformed format diagnostics contain only
  categorical and per-role counts, transmitted/omitted counts, and deterministic
  coverage booleans/counts—never aliases, OCR text, JSON, values, or hashes.
- **Scope:** no geometry, OCR authority, timeout, retry, database, rollout, or
  save-gate behavior changed. The allowlist is included in the existing request
  bound and is not counted as a generated field item.
- **Evidence:** focused JVM tests cover generated transport, strict restoration,
  private diagnostic content, prompt size, and unchanged unknown/duplicate
  reasons. Fresh exact-APK physical-device proof remains required.

## 2026-08-24: Wrong Field-Role JSON Kinds Review Immediately

- **Why:** device field output reached strict parsing but used a non-array JSON
  kind for a role selection. The prompt lacked one complete neutral shape, and
  all role-kind failures collapsed to one code and retried deterministically.
- **Prompt contract:** one exact safe 12-key object now demonstrates
  `LOW_CONFIDENCE`, `UNKNOWN`, false visibility, zero diagnostic confidence, and
  empty `sr`/`dr`/`cr`/`er` arrays. All role selections must remain arrays for
  zero, one, or many items and may use only generated request `ALIASES`.
- **Strict evidence:** scalar, null, object, and primitive values are never
  coerced. A wrong role kind records only its role key and JSON-kind category;
  no raw response, value, alias, OCR, coupon text, or hash is exposed.
- **Lifecycle:** completed-response schema violations enter review on attempt
  one with zero Coupon writes. Transport/native inference exceptions retain the
  bounded retry policy; timeouts remain recovery-required review.
- **Evidence:** focused parser, verifier, worker-policy, prompt, and model tests
  cover every role key/kind, privacy, no coercion, prompt size, immediate review,
  zero writes, and unchanged inference retry. Device replay remains required.

## 2026-12-09: Review field confidence pilot

Files changed:

- `app/src/main/kotlin/com/example/coupontracker/domain/usecase/CandidateFieldReviewPolicy.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/intake/IntakePresentationAdapter.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/viewmodel/CouponFormViewModel.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/screen/CandidateFieldReviewRow.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/screen/CouponFormScreen.kt`
- `app/src/main/kotlin/com/example/coupontracker/ui/components/UnifiedCouponForm.kt`
- tests: `CandidateFieldReviewPolicyTest`, `CandidateSnapshotPresentationTest`
  (`IntakePresentationAdapterTest`), `ReviewedExpiryInstantTest`,
  `ResolveCandidateReviewUseCaseTest`, `CandidateReviewSaveUiStateTest`,
  `CouponFormReviewDraftZeroWriteTest`
- `docs/superpowers/specs/2026-12-09-review-field-confidence-pilot.md`,
  `docs/knowledge-base/detailed/review-field-confidence-pilot.md`

Why:

- A correctly cropped, reviewable coupon stayed blocked when one field was
  uncertain: the adapter dropped the REJECTED crop-OCR code readings and typed
  reasons, the form gave no per-field signal, and an untouched expiry always
  failed the exact-ms crop gate because the form round-trips it through
  `MM/dd/yyyy`.

What it solves:

- Each review field shows "Strong match" / "Check this" / "Couldn't read"
  (text plus colour), the owned crop sits beside uncertain fields, disputed
  codes offer the exact persisted readings with none preselected, and an
  untouched expiry keeps its persisted instant so it saves.
- Opening, editing, selecting and leaving the draft write nothing; saving is
  still the explicit button through the unchanged review gates.

How good it is:

- Labels are derived on read from existing typed rows: no schema change, no
  OCR threshold change, no new mutation path. The expiry fix is narrow (same
  local day only). Rules and postmortem are in
  [review-field-confidence-pilot.md](detailed/review-field-confidence-pilot.md).

Remaining risk:

- App evidence may differ from the prototype fixtures (D002 may not reach the
  disputed state on device); device proof needs explicit user approval because
  the install migrates the user's database to version 23.
- Re-screenshot of the same coupon rewrites the existing Coupon via
  `saveOrMergeCoupon` (open user decision).
- User-corrected expiry is still blocked (separate follow-up).

Tests/evidence:

- Failing-first per commit (compile red, then green). Full
  `:app:testDebugUnitTest`: 1422 tests, 1 failed (baseline environmental
  `ForegroundSurfaceBoundaryDetectorTest`, untracked fixture missing from the
  snapshot), 6 skipped. `check_candidate_pipeline_invariants.py`,
  `check_agent_framework.py`, `git diff --check` pass.

## Android hybrid review integration, 2026-12-13

- Date and scope — 13 December 2026. Local review-only Android integration.
  See [product spec and amendments](../superpowers/specs/2026-12-13-hybrid-main-app.md).
- Files changed — The runtime subset under `couponprototype` comes from
  453736cbf. Candidate layout, geometry, crop persistence and reconciliation
  retain the measured edges and lossless crop. HybridCandidateAdapter,
  verification, scheduling and stage leases connect OCR and bounded fallback
  to persisted review evidence. Field policy and the review row present hints.
  Focused tests cover these boundaries. The prior foreground-modal test has
  its unchanged input files from 0a7c7c839 again.
- Why and incident — Headless extraction could produce verified fields while
  Android review had no way to use the same output.
- First loss — CandidateLayoutProposalEngine chose a separate layout before
  a candidate reached the crop field reader.
- Root cause — Two executables had independent detector and OCR paths.
  The app also padded and JPEG-encoded crops, changing their pixels.
- Why previous process missed it — The headless five-image proof did not
  exercise Android WorkManager, persisted review or repository readback.
- What it solves and how — Gallery and Share use the existing candidate path.
  In review mode, measured surfaces get lossless crops and the same parser.
  Only owned, eligible evidence reaches the editable review. Dates still use
  the app's capture policy. A single Gemma request per revision may point to
  uncertain crop OCR lines. The review label shows those lines as hints, with
  no model prefill. Explicit confirmation remains the sole save authority.
- Prevention added — Tests cover ownership, mixed crops, stale revisions,
  failed layout reservations, unavailable models, malformed and cross-crop
  responses, weak date anchors and isolation of rejected suggestions.
  An opt-in instrumentation test checks five digest-pinned inputs through
  WorkManager, presentation, user-confirmed save, readback and replay.
- How good it is — Good at the unit boundary. No release or device claim.
- Tests and evidence — Focused suite and normal debug suite using Java 17.
  1,427 passed, zero failed, six migration tests skipped. Both debug APKs,
  candidate invariants and whitespace checks passed. The full run initially
  lacked the base modal fixture. It passed after restoring the original pair.
  MCP status available, with insufficient Kotlin graph coverage. Source
  confirmed the worker paths.
- Remaining risk and prevention gap — The runtime subset and prototype can
  drift. Real mobile inference, new layouts, user review and current five
  device outcomes require separate evidence. No database migration here.
- Follow-up — Independent Tester verifies the exact commit on an isolated
  target. Revert this integration to restore the prior Android readers.

## Android hybrid instrumentation setup, 2026-12-13

- Files changed — HybridCandidateReviewTest, the integration spec and this record.
- Incident and first loss — The isolated run stopped at Hilt injection before
  any screenshot reached the Android pipeline.
- Root cause — Eager review use case and repository injection transitively
  requested WorkManager before the harness installed its worker factory.
- Why missed — APK assembly verifies bindings without creating the test graph.
- Prevention and solution — Inject providers and resolve them only after
  WorkManager initialization. Keep fixture hashes and all assertions intact.
- Quality and evidence — Good at compilation. Debug instrumentation rebuilt,
  unit tests and debug APK up to date, invariant and whitespace checks passed.
- Remaining gap and follow-up — The independent emulator run must still prove
  initialization, extraction and reviewed saves. Production code is unchanged.

## Ticket Wallet on hybrid review, 13 December 2026

- Incident and first loss. The hybrid build saved reviewed coupons but
  MainActivity, navigation and the form still rendered the older UI.
- Root cause. The hybrid checkout descended from the review snapshot
  0225ca6f7. Ticket Wallet landed separately on 0a7c7c839.
- Why the previous process missed it. The headless checks exercised no
  Android screens. The five Room saves exercised draft values, without
  confirming their presentation.
- Solution and files. App theme, launch resources, licensed type, shared
  components and routes use the Ticket Wallet presentation delta. The
  review adapter and ViewModel keep the later field labels, OCR hints,
  code choices, absence and expiry handling. The session DAO and source
  store add read-only source lookups for Details and Review. The UI state
  matrix records the display and fallback rules.
- Prevention added. The source query requires the saved ID and crop URI.
  Resolve one readable source within its session. Existing recovery,
  no-write, confidence and exact-expiry tests run beside crop alignment,
  DAO and source-store tests. A whole-branch replacement would lose the
  hybrid extraction.
- Quality and evidence. Good at the source and unit boundaries. 70 focused
  tests passed. The full Java 17 debug suite passed 1,431 with six skips.
  App and instrumentation builds, candidate invariants and whitespace passed.
  MCP status available with missing Compose symbols. Checked the exact Git
  sources directly.
- Remaining prevention gap and follow-up. Independent Tester must verify
  the combined screens, in-place emulator update, retained rows, theme and
  font scaling, source viewer and five reviewed saves. No phone install or
  native model verification in Developer checks. Revert the UI commit to
  restore the previous screens without changing extraction or schema.

## Hybrid review completion, 13 December 2026

- Incident. Two of five saved uploads still needed attention in Vault.
- First loss and root cause. CommitProcessingCandidateUseCase and
  ResolveCandidateReviewUseCase counted every review status. A secondary
  hybrid surface could hold only observed crop OCR after identity denial,
  with no review form and no available crop recovery.
- Why the previous process missed it. The five-case test checked saved
  values, replay and priority edits without reading the final session.
- Prevention added. CandidateReviewSettlement checks the active graph,
  owned boundaries, committed sibling, single diagnostic and live leases
  in the review transaction. Only a qualifying graph can discount those
  companions. HomeViewModel runs the same check before queue observation
  for matching previously reviewed sessions. Preserve all evidence and
  coupon edits. No change to review eligibility or automatic saving.
- Quality and evidence. Good at the Room boundary. CandidateReviewSettlementTest,
  ResolveCandidateReviewUseCaseTest and ReviewedCandidateCommitTransactionTest
  cover startup, rollback, acceptance, rejection, active work, mismatched
  evidence and replay. HybridCandidateReviewTest now also checks completion,
  counts and the attention feed. MCP status available with incomplete
  symbol coverage. Checked exact sources directly.
- Remaining prevention gap. Independent testing must confirm an in-place
  upgrade with the two open sessions, restart and the five saved uploads
  on Android. Other diagnostic shapes remain open for investigation.

## 2026-12-13 — Ticket Wallet model setup

- HomeScreen, HomeViewModel and HomeBannerPolicy used the legacy Qwen
  download flag to advertise a second setup even on a Gemma device.
  The Vault now shows only startup and upload alerts. SettingsScreen,
  ModelImportViewModel and LicenseGateScreen manage Gemma Vision only.
- CouponDetailScreen and DetailViewModel retire the separate offer cleaner.
  Details attributes known Gemma and OCR results, gives other completed
  checks a neutral title, and hides old Qwen setup errors. Strings and
  visible actions changed. Stored coupons and model files keep their data.
- Coverage is good for the Compose routes. HomeBannerPolicyTest checks
  healthy, dismissed and competing alerts. CouponCleanupPresentationTest
  checks attribution and old errors. ModelImportViewModelGemmaDeleteTest
  checks Gemma state. MCP was available but missed Kotlin symbols, so the
  paths were checked in source. Follow up on the phone after upgrade.
  Legacy adapters and the unmounted AddFragment are outside this UI change.

## 2026-12-13 — Selectable coupon models

- Why. SettingsScreen and ModelImportViewModel only installed Gemma Vision.
  HybridCandidateAdapter had no way to send an uncertain coupon field to
  another compatible model.
- Files and behavior. CouponModelPicker uses Files or public HTTPS through
  SecureModelDownloader. CouponModelStore stages a bounded MediaPipe file
  privately, hashes it and keeps the previous selection through cancellation
  or failure. IGemmaVisionService, GemmaVisionService, GemmaVisionRuntime,
  GemmaVisionRemoteGateway and GemmaVisionNativeEngine reuse the existing
  process, deadline and admission controls for text inference.
- Guardrails. CouponFieldHarness prepares an explicit CouponFieldRequest
  for each CouponFieldProvider. The selected text reader suggests one line
  for the first uncertain field. Other gaps remain for review. Two reordered
  sample prompts must both pass before selection. GemmaVisionStreamingCompletion
  rejects malformed and oversized output. Gemma Vision keeps multi-field JSON. CandidateCropExtractionService
  and CandidateFieldReviewPolicy expose model pointers for confirmation
  only. The deterministic readings and save rules retain authority.
- Failure evidence. Android ZipFile rejected MediaPipe’s four-byte prefix.
  The store checks bounded, aligned STORED headers without unpacking.
  SmolLM 135M and TinyLlama loaded on the emulator but gave prose, echoed
  the prompt or repeated a choice across swapped inputs. Remove examples
  from the live prompt. Reject ambiguous replies even if they contain a
  plausible number.
- Quality. Good coverage of the boundary in CouponModelStoreTest,
  SecureModelDownloaderTest, CouponFieldHarnessTest, GemmaVisionStreamingCompletionTest,
  GemmaVisionRuntimeTest, HybridCandidateAdapterTest and CandidateFieldReviewPolicyTest.
  SelectableCouponModelTest is opt-in with a private model and synthetic crop.
  Developer checks passed 53 focused tests and 1,450 of 1,456 app tests with
  six skipped. Debug and instrumentation builds and candidate invariants
  passed. Real-model checks established safe refusal only. A successful
  end-to-end selection remains unverified. MCP was available but missed
  Kotlin symbols. Checked the paths in source.
- Risk and follow-up. A successful synthetic probe does not establish field
  accuracy, multilingual support or performance on a particular phone.
  Validate each intended model and device, including low space, cancellation
  and switching back to vision. See the revision 3 selectable models spec.

## 2026-12-13 — Multiple field suggestions across eligible coupons

- Files and reason. CouponFieldHarness previously stopped after the first
  uncertain field for text readers. HybridCandidateAdapter and
  CandidateStageLeaseCoordinator then spent the entire screenshot's field
  allowance. Revision 4 of the selectable coupon models spec updates both
  limits for Gallery and Share.
- Behavior. Each eligible owned crop can reserve one field batch under its
  live verification lease. A legacy session reservation, previous layout
  call or consumed crop still blocks reuse. Numbered choices run serially
  under the original shared response budget. JSON stays one request.
  Keep verified and absent fields locked, discard conflicting pointers and
  preserve earlier valid choices on timeout. Review remains explicit.
- Quality. Good controlled coverage. CouponFieldHarnessTest,
  HybridCandidateAdapterTest and CandidateStageLeaseCoordinatorTest cover
  field failures, distinct sibling results, lock preservation, lease expiry,
  concurrent owners and replay. These and CandidateFieldReviewPolicyTest
  passed 48 focused checks. The candidate invariant script passed.
- Risk and follow-up. Real OCR may omit a field or offer the wrong line,
  and serial requests can cost time. Run MultiCouponHarnessTest only on a
  disposable emulator with five private screenshots. Count eligible siblings
  and genuine suggestions separately from the controlled tests. No automatic
  saves or model accuracy claims follow from these tests.

## 2026-12-14 — Visual amount review in the shared harness

- Incident/failure. The review form could suggest 7500 for a printed ₹500
  even though crop parsing had withheld the amount. A multiline offer
  could also lose its independent merchant anchor during a price dispute.
- First loss. HybridCandidateAdapter projected the selected raw line without
  checking the description veto. Without a supported merchant or offer the
  existing ownership check also refused the multiline case.
- Root cause. CouponFieldHarness checked the selected line's origin but
  never reconciled its numeric content with the pixel evidence.
- Why previous process missed it. Tests verified line ownership, blank
  prefills and zero writes. A wrong suggestion can satisfy all three.
- Prevention added. CandidateCropFieldParser reuses positioned token pairs
  and separately checks a repeated identity in a logo, caption and offer.
  CouponPipeline keeps store recovery separate from offer proof. GlyphEvidence
  and CropOcr compare the mark against alternative symbols and require
  digit-only Tesseract agreement at both scales. CandidateCropExtractionService
  and CandidateFieldReviewPolicy preserve original spans and expose only a
  rejected VISUAL_AMOUNT_REREAD offer requiring explicit confirmation.
- Quality and tests. VisualAmountReviewTest exercises real rendered marks,
  foreign currencies, true digits and damaged glyphs. Harness, adapter and
  review policy tests cover provider independence, identity, stale geometry,
  disputes, incomplete proofs and locks. MultiCouponHarnessTest checks
  provenance and blank prefills. Compare the entire suggested offer against
  the independent reference separately from its verified fields.
- Remaining prevention gap. The detector and both OCR engines can still
  miss or disagree on small or connected glyphs. No general accuracy
  claim follows from the five development images. Unproven offers stay
  editable. Revert the revision 5 change to roll back.

## December 13, 2026 — Gallery captures between clipped cards

- Incident and first loss. One measured card contained only two footer controls.
  In the complete card ML Kit fused one currency sign with the price, and
  Tesseract disagreed on the other price. The parser lost the store anchor.
  Hybrid projection had no accepted headline or store to bind the code and expiry.
  The wallet counted two measured regions as drafts despite zero editable results.
- Why previous checks missed it. Five reviewed uploads covered real saves
  and replay, but did not test a two-price dispute with no editable companion.
- Prevention. HybridCandidateAdapter filters isolated sibling footer rows.
  CouponPipeline and CandidateCropFieldParser require a matching rating
  caption, separate logo and headline. GlyphEvidence compares each segmented
  mark with foreign signs and lookalikes. CropOcr checks the isolated digits
  at two scales. A disagreement leaves the amount unresolved. Only the proven
  crop lines are corrected before the existing ownership and bundle checks.
  CouponProcessingModels advances to v34 so a fresh upload reprocesses older
  unsaved input. CandidateReviewSettlement retains v33 reconciliation.
- Recovery. HomeScreen and HomeViewModel check visible queue cards through
  IntakePresentationAdapter. CouponFormScreen offers crop recovery with a
  durable unsaved source when no draft can open. The upload count describes
  uploads, not coupon drafts.
- Quality and evidence. Good within the measured layouts. HybridCandidateReviewTest
  checks a private input by digest and negative currency glyphs. The original
  five-case review harness checks replay and edited rows. HybridCandidateAdapterTest,
  IntakePresentationAdapterTest and CandidateReviewSettlementTest cover
  disagreement, unrelated text, diagnostic crops and previous-version sessions.
- Remaining prevention gap. Additional fonts and layouts may still require
  review. This change leaves automatic saving closed. Verify subsequent
  automatic eligibility and duplicate handling separately on the exact device.

## December 13, 2026 — Direct gallery editing and scoped automatic saves

- Incident. A valid gallery image reached a list of unusable results. Even a
  complete draft required extra steps, and a completed session could reopen as
  an empty result.
- First loss. Mode resolution selected either review-only hybrid extraction
  or the separate automatic path. Presentation did not load the selected
  Coupon from a completed session.
- Root cause. The existing automatic mode did not use the measured hybrid
  surface. The form assumed an unsaved candidate and treated multi-candidate
  selection as another screen. The date control also lacked a way to distinguish
  a user-selected replacement from a date-only rendering of an exact instant.
- Why previous checks missed it. The review harness explicitly accepted
  drafts. A literal invariant required the old screen and button. Neither
  checked the no-click path through a linked automatic result.
- Prevention. GalleryAutoSavePolicy limits the debug option to one claimed
  gallery image. The coordinator checks durable intake. Verification requires
  one isolated measured card with all four supported fields. The commit
  transaction rechecks the submitted image, current spans, boundary, timestamp,
  accepted bundle and collisions. Source replays retain the linked edits.
  Diagnostic-only v33 sessions disappear from Home only when a newer matching
  gallery save still links to a Coupon. The Check coupon form opens saved rows
  or editable drafts directly. It switches eligible crops inline and withholds
  Save on unsafe recovery. A user-picked expiry requires an explicit Save,
  matching session, candidate, revision, instant and USER evidence.
- Evidence and quality. Host tests exercise a real Room and repository commit
  with only the installed flag mocked, rollback, replay after edits, duplicate
  offers and codes, no-write recovery, date selection and session settlement.
  The UI invariant now checks direct editable bindings, recovery and identity.
  The closed debug APK and instrumentation APK build. MCP status available,
  with Kotlin absent from the graph. Source and runtime checks own this proof.
- Remaining prevention gap. Device qualification remains separate. Run the
  five-image and original EXIF probes on the physical phone before activating
  the debug option. Confirm unchanged saved values, expired wallet visibility
  and replay after an actual edit. Release and default builds keep the option
  off. Reinstall the closed debug build without clearing data to roll back.

## 2026-12-14 — Gallery harness and direct editing

- Incident. A gallery user could be asked to draw a rectangle before
  seeing extracted fields. An automatic price recovery from another
  branch would have bypassed the harness’s explicit confirmation.
- First loss. Candidate presentation routed through a separate chooser
  and exposed crop recovery when no safe draft was available.
- Root cause. The gallery and field harness diverged after the shared
  base. Gallery presentation treated manual crop selection as a recovery
  action and its historical amount path treated a reading as supported.
- Why previous checks missed it. Isolated OCR tests ended before form
  submission. The former navigation check even required the crop prompt.
- Prevention added. Open Check coupon with editable values and inline
  coupon switching. With no isolated draft, offer separate manual entry.
  Restoring the old crop route observes the same session. The harness
  retains crop ownership, scoped model suggestions and explicit price
  confirmation. Gallery eligibility stays disabled in the default build.
  The opt-in Android test records initial evidence before simulated
  answers and checks reviewed save, subsequent edit, Home and Details
  data sources, Room and a new URI with identical bytes.
- Evidence and quality. The focused suite passed 88 tests. The full
  Java 17 unit suite passed 1,477 with six skips. Both debug APKs built
  using the matching local native libraries. Candidate and agent
  invariants passed. MCP status available, Kotlin missing from graph,
  confirmed against source.
- Remaining prevention gap. Device results are separate. Form actions
  simulated through the ViewModel do not prove touch behavior. Automatic
  saving still needs independent qualification. Roll back with the
  prior closed build, preserving application data.

## 2026-12-14 — Publish the edited row after repository normalization

- Incident. The five-screen emulator check stopped on a no-code coupon
  after a successful edit. The four visible values matched. Room and
  the form disagreed on field trust.
- First loss. The edit branch published its local copy after update.
- Root cause. The repository marks user-edited fields as confirmed
  during persistence. The local copy still carried the original OCR
  metadata when the first save involved no text changes.
- Why previous checks missed it. Earlier cases changed field text on
  initial confirmation and already had user-confirmed metadata.
- Prevention added. Read the same ID back and project that object into
  the saved row, editable row and form fields. Missing or mismatched
  readback cannot report success or trigger another write.
- Evidence and quality. Both new tests failed before the correction.
  All six form tests then passed. Full debug suite passed 1,479 with
  six skips. Debug APKs built. Both invariant checks passed. MCP
  status available, Kotlin graph insufficient, source verified.
- Remaining prevention gap. Repeat the unchanged five-screen emulator
  check on this exact commit. Readback alone does not exclude a
  concurrent update between writing and reading. Roll back this
  change independently of the gallery integration.

## 2026-12-14 — Diagnostic rough isolation on a disposable emulator

- Incident and first loss. Returning measured regions with no verified
  ownership ends layout before rough vision recovery can be measured.
- Root cause. A nonempty set of measured surfaces can contain zero safe
  coupon boxes. Previous end-to-end checks proved a safe refusal, leaving
  the separate recovery path untested.
- Prevention added. An opt-in Android test checks the emulator, fixture
  hashes and real vision installation before one health check and at most
  one rough-seed call. An empty vision slot may receive a verified model
  through the ordinary importer. It records admissions, stage, latency,
  boxes and rejection reasons in private storage without opening a coupon
  session. Refined boxes confer no save authority.
- Evidence and quality. All 29 focused tests passed. The full suite passed
  1,479 with six skipped. Both debug APKs built. Candidate and agent
  invariants passed. MCP available, isolated graph incomplete, confirmed
  through the primary graph and isolated source.
- Remaining prevention gap. The separate Tester run determines whether
  real inference and useful refinement are possible. No application code
  changed. Removing the diagnostic does not alter production routing.

## 2026-12-14 — Explicit activation for the rough isolation test

- Incident and first loss. A verified model was installed, but the
  default vision control returned USER_DISABLED before any admission.
- Root cause. Missing gated secure settings read as false. The first
  test covered installation and the default gate, leaving activation
  through the normal health check unmeasured.
- Why previous checks missed it. Model availability and verifier
  activation are separate. A successful import proves only the former.
- Prevention added. A separate one-shot opt-in requires the matching
  disabled baseline, zero admissions and an already verified model.
  A READY health result permits Settings activation. The passive gate
  must then allow inference. The test restores the disabled setting
  in finally and records the result privately.
- Evidence and quality. The 53 focused tests passed. The full suite
  passed 1,479 with six skipped. Both debug APKs and invariant checks
  passed. MCP available, ambiguous names checked in source.
- Remaining prevention gap. Only Tester measures the enabled scenario.
  Process death may prevent restoration, so inspect the final report
  on the disposable emulator. No production behavior changed.

## 2026-12-14 — Vision recovery when no measured coupon can be selected

- Incident and first loss. In CandidateLayoutProposalEngine.resolve a
  nonempty hybrid result ended layout before independent vision recovery
  even when CandidateSelectionPolicy selected nothing.
- Root cause. Measurements were treated as a terminal result even without
  ownership. Earlier tests covered the safe refusal and an isolated model
  probe. Neither exercised the connection between those paths.
- Prevention added. LayoutResolutionWorker requests recovery only in
  authoritative review mode. Keep mixed or usable inputs on the fast
  path. Independently measure the same pixels and use the existing single
  reservation for either measured ID classification or rough search.
  Require corroborated local evidence, independent closure and isolation.
  Keep the original rejected regions on denied or unsuccessful vision.
  No model output confers a field or write permission.
- Evidence and quality. CandidateLayoutProposalEngineAdmissionTest and
  related tests passed 38 checks. Debug unit suite passed 1,483 with six
  skips. Both APKs, candidate and agent invariants and whitespace passed.
  MCP available with incomplete Kotlin coverage, confirmed in source.
- Remaining prevention gap. Good routing evidence, device recovery still
  unproven. Revision 4 and PhoneVisionIsolationTest separate actual
  recovery from diagnostic requests on the same five phone inputs. The
  test uses isolated settings and never initiates a save. Validate crop
  usability separately from field accuracy and reviewed saves. Revert
  this scoped change if layout regresses.

## 2026-12-14 — Independent grid measurement before visual adjudication

- Incident and first loss. A four-card grid had zero usable crops.
  CandidateLayoutProposalEngine bypassed the gutter search after two
  inset boxes showed redemption text. Neither passed closure at full size.
- Root cause. Text inside an offer was enough to stop searching for its
  measured enclosure. Vision could classify only the submitted rectangles.
- Why previous checks missed it. They proved routing and safe rejection
  without comparing the submitted geometry to the available closed cells.
- Prevention added. In all-unowned recovery require one distinct measured
  cell per original card, a shared bounded OCR span on the same pass, an
  offer per tile and a closed two-dimensional grid. Reuse the topology
  policy's existing geometry test. Keep the general route on mismatch
  and preserve the final visual, closure and selection gates. Revision 5
  adds a one-image phone probe without additional diagnostic inference.
- Evidence and quality. Nine focused admission tests passed, including
  conflicting, partial, overlapping and unrelated inputs. Java 17 unit
  suite passed 1,485 with six skipped. Debug app and test APKs, candidate
  and agent invariants and whitespace checks passed. MCP available with
  no Kotlin symbol matches for this path, confirmed in source.
  Orchestrator emulator replay with simulated positive decisions on app
  c9288282 and replay APK 18053fe1 changed D027 from zero to four viable
  crops (IoU 0.9668–0.9768). D011 and D042 remained at two each, D058
  at zero. Unknown, partial and rejected decisions selected zero on D027.
  On the Moto at 99d44e618, one Gemma Vision request for D027 yielded
  4/4 usable, nonoverlapping crops (IoU 0.9668–0.9768). Vision took
  110,494 ms of the 145,786 ms probe.
- Remaining prevention gap. The phone probe verified isolation on one
  screenshot. It did not test field accuracy, saving or unseen layouts.
  Retain the one-request limit and original unowned result when recovery fails.
  Revert this change for rollback.

## 2026-12-14 — Continue confirmed saves across a gallery grid

- Incident and first loss. Four owned crops were available. The form
  sent a terminal save event after one confirmation. Replay recognized
  only a single linked record. Some deterministic defaults also contained
  currency or code conflicts, even on a complete crop.
- Root cause. CouponFormViewModel treated a single accepted command as
  session completion. IntakePresentationAdapter rebuilt defaults from
  accepted raw values independently of CandidateFieldReviewPolicy.
- Why previous checks missed it. Isolation probes ended at geometry and
  the prior form scenario expected at most one save per image.
- Prevention added. Read the committed revision after each multi-card
  save and advance to an eligible peer with a new draft. Recognize an
  intact set of current links and return to the wallet on replay. In
  review only, preserve caption case from the line preceding the offer,
  withhold conflicting bare amounts and show a single mixed code with
  look-alike characters as a choice. Preserve raw evidence and save gates.
- Evidence and quality. Good for reviewed saves. GridReviewFlowTest on
  disposable API 36 replayed the measured Moto decisions on D027. Real
  crop OCR supplied four stores, two offers, one code and both printed
  expiries. Two expiries remained empty. Simulated users supplied two
  offers and three codes. Independent input variants with digit zero and
  letter O each wrote zero before review, then four distinct rows, with
  collection, detail, edit and repeat-upload checks. Host tests covered
  refusal, stale selection, missing evidence and single-card behavior.
- Remaining prevention gap. OCR errors remain in the stored readings.
  Verification of the disputed character still requires the user.
  Conservative review can also hold a correct reading. The emulator
  did not exercise live inference or human taps. The app team should
  check further layouts before broader rollout. Revert this change to
  restore the previous form behavior.

## 2026-12-14 — Measured layout response cost

- Incident and first loss. D027 took 110,494 ms in one Moto model call,
  145,786 ms for the complete probe. The first avoidable work was the
  per-card repetition of JSON keys in both prompt and generated output.
- Root cause. GemmaVisionPrompts repeated the v3 object template and
  LayoutAdjudicationJsonParser required all those keys. Previous checks
  counted admissions and usable crops, missing the per-row payload cost.
  The baseline has no native timing split to quantify that cost.
- Prevention. GemmaLayoutAdjudicator now uses v4, one template plus
  stable IDs. Require one five-value row per ID, exact role and edge
  states and two Boolean flags. Reject malformed or mixed batches.
  Replace the old key invariant with checks for the new schema. Keep
  crop rendering, local proof, ownership and review gates unchanged.
- Evidence and quality. A synthetic four-card reply shrinks from 237 to
  153 bytes. The one-, four- and twelve-card size and refusal controls
  passed along with 49 focused checks, 1,493 host passes, six skipped,
  both debug builds and invariants. All 19 guard removals failed the
  static check in memory. MCP available with no relevant Kotlin matches.
- Remaining gap. The smaller payload does not establish faster inference
  or continued model accuracy. The orchestrator should compare D027 on
  the same Moto for speed and four isolated crops before rollout. Revert
  this scoped change for rollback.

## 2026-12-14 — Restore per-proposal decisions on the Moto

- Incident and first loss. Version 4 failed at model response framing
  on D027. One request used 144 prompt and 232 output tokens before
  FRAMING_INVALID. No decisions or usable crops reached adjudication.
- Root cause. The compact template did not elicit a valid envelope on
  this run. Queue delay was zero. No evidence identifies the specific
  invalid character. Previous size and parser tests used synthetic
  replies and could not establish model compliance.
- Prevention. Restore the v3 per-ID template, parser, diagnostics,
  contract tests and candidate invariant. Trim only explanatory words
  in GemmaVisionPrompts. Keep the one-request limit, ownership checks,
  exact field authority and explicit review. Require matching measured
  crops on the device before accepting latency gains.
- Evidence and quality. All-offer prompts for one, four and twelve IDs
  fell from 893/1055/1493 to 757/919/1357 bytes. The orchestrator's
  D027 precommit comparison on the same Moto and model retained four
  identical disjoint crops. Vision took 89,460 ms versus 110,494 ms
  (19.0% lower), the whole probe 125,558 ms versus 145,786 ms. The
  46 focused tests passed, 1,490 full host tests passed, six skipped,
  both APKs and both invariant checks passed. MCP available, Kotlin
  symbols unavailable, checked against source.
- Remaining gap. This single comparison cannot establish repeatability,
  wider speed gains or reviewed field accuracy. For regressions restore
  the measured-layout files from bd7df5ae3 and preserve the review flow.

## 2026-12-14 — Confirm disputed prices and codes from owned crop pixels

- Incident and first loss. On the four-card input the regular crop reader
  dropped one currency mark and read another as a digit. Two codes had
  lookalikes. Review left two descriptions blank and offered only the
  primary disputed tokens.
- Root cause. The ordinary review path lacked focused readings for these
  conflicts. Prior tests supplied entire missing fields from fixtures,
  proving persistence while hiding the typing burden.
- Prevention. In validated review-only crops, use existing currency ink
  separation and independent two-scale digit checks for one isolated
  amount. Preserve surrounding words. Match a scaled ML Kit word against
  the original code box and permit only observed O/0 and I/1 differences.
  The policy checks crop IDs and span membership. These rows remain
  rejected for automatic use. The user may select a reading or edit it.
- Evidence. D027 only on disposable CT_Grid_Save_1214, with layout
  replayed from the phone and simulated review. Both descriptions were
  available for confirmation. Three code decisions used actual readings.
  The letter choice required no typing, the digit choice one manual
  correction. Both runs wrote zero before confirmation, four after
  review and retained all four and an edit on replay. Controls rejected
  ordinary digits, a foreign sign and mismatched digits. 47 focused
  tests and 1,491 host tests passed, six skipped. Both debug APKs,
  candidate invariants and agent-framework checks passed. MCP available
  with insufficient Kotlin results, verified against source.
- Remaining prevention gap. Neither code choice proves the printed glyph.
  This covers one layout with simulated choices, not real UI taps,
  broader accuracy or inference speed. Revert this scoped commit to
  restore the prior review behavior and keep the same save gates.

## 2026-12-14 — Avoid redundant vision on proven Gallery review grids

- Incident and first loss. D027 spent 89,460 ms on one Moto layout call.
  CandidateLayoutProposalEngine routed even a complete independent grid
  to vision. CandidateCropExtractionService also requested visual checks
  when only expiry was missing.
- Cause and missed coverage. Recovery skipped the normal repeated-grid
  role check. Screen OCR merged or dropped code and action rows. Earlier
  emulator tests replayed the layout decision and used an unavailable
  model, hiding the cost of both requests.
- Prevention. LayoutResolutionWorker opts in only for a fresh Gallery
  review session. After one-to-one geometry checks, require an offer,
  single code token and later action in each cell's own bounded OCR,
  RepeatedGridCouponRolePolicy, selection and original-pixel closure on
  all cells. Uncertain cells retain one-shot fallback. The temporary
  reads cannot supply fields. CandidateVerificationWorker checks current
  disjoint peers. Keep expiry UNKNOWN for review when no signal or
  conflict exists and all other checks pass. Preserve all write gates.
- Evidence. On D027 the isolated Moto probe measured 6,973 ms layout
  and 3,399 ms crop analysis, 10,372 ms combined. Four unchanged crops,
  no model entries, two amount checks, three code checks and two supported
  expiries. The phone did no wallet work. The final test APK differs
  only in GridReviewFlowTest, which replaced the layout replay with
  strict zero-call checks. Production and PhoneVisionIsolationTest match
  the phone run. On the disposable emulator both simulated O and 0
  choices saved four after review, zero before, preserving the edit and
  count on replay. The separate grid probe also passed on the emulator.
  45 focused tests and 1,495 host tests passed, six skipped. Both debug
  APKs and candidate and framework checks passed.
- Quality and remaining prevention gap. Good for this measured layout.
  The prior model time and new combined timing have different scopes.
  No speed claim for uncertain layouts or the model itself. Keep testing
  weak geometry, missing action and expiry headings. Broader grids and
  real review taps remain unproven. Roll back this commit if needed.

## 2026-12-14 — Exercise code confirmation on the five Gallery inputs

- Failure and cause. HybridCandidateReviewTest compared a disputed blank
  draft code to the final answer. D019 had the exact reading but the form
  required confirmation. The earlier test also treated every null code
  as NOT_VISIBLE and stopped before reporting subsequent inputs.
- Prevention. For a disputed blank simulate a choice from the actual
  crop alternatives using the sealed digest. Check the entire reviewed
  coupon before saving. Keep typed absence distinct. For unreadable code
  with no positive or proposed value require independent, image-bound
  confirmation that no code is visible. Collect pre-save mismatches only
  after checking no new rows, fail the suite at the end and abort on
  unsafe writes. Check priority and identity on replay.
- Regression control. The Moto run with disputed-code confirmation alone
  saved four exactly and refused D051 before save. Its expected null
  alone cannot answer whether a code is visible. Preserve this refusal
  without the review argument. A mismatched digest cannot supply an answer.
- Outcome and limits. The isolated Moto run with explicit confirmation
  passed all five reviewed saves in 25.968 seconds. Readback matched all
  fields and crops. Replay preserved priority and count. The host suite
  passed 1,495 with six skipped. Both debug builds and invariant checks
  passed. This is evidence for the review API on five inputs. Simulated
  selections do not prove automatic correctness or manual UI interaction.
  No runtime, schema or answer-key change. Revert the test commit to undo.

## 2026-12-14 — Uploaded coupon reading and review

- The upload form showed the source after the fields at one scale and
  repeated crop thumbnails in individual warnings. The generic spinner
  gave no return path once processing had a durable session.
- Put the source first, with separate full-screen and fit controls.
  Scroll the width view to the selected coupon using the same fitted
  rectangle as the overlay. Keep source resolution, crop fallback and
  saving independent of display scale. Use a one-line label hint for
  uncertainty and retain only actionable choices beneath the field.
  Format complete dates only for display.
- The reading screen uses indeterminate progress. Queue guidance and the
  Vault button require a session ID. Going back does not enqueue work.
  Restore the outer theme background and icon contrast when leaving the
  task. Reading the transient window state left dark icons on dark Vault.
- Java 17 implementation checks passed with 1,498 tests passing and six
  skipped, including new coverage for inline hints, date formatting and
  selection alignment. After a heap failure in OriginalCorpusMetamorphicTest,
  that test passed separately and the full suite passed using a temporary
  1,200 MB test worker heap. Both debug assemblies, candidate invariants and
  framework checks passed. These checks do not establish device-specific
  legibility, accessibility or extraction accuracy. Verify scrolling,
  returning from full screen and switching candidates on device.

## 2026-12-14 — Confirm a code in the review field

- Earlier chips and placeholders left an apparently empty field even
  with candidate readings. Displaying the text as an accepted value
  would let a suggestion reach Save without confirmation.
- Keep pending readings in Compose memory for one session and candidate.
  Show the current choice in the input, reserving its full width for
  long codes. Only direct editing or confirmation updates the draft.
  Block pending saves. Ask about unknown absence only on Save, since
  dismissing a suggestion says nothing about code visibility.
- Remove the shared form's clipboard diagnostics path. Keep review
  category, image and manual URL options and avoid an empty toggle.
- Java 17 checks passed with 19 focused tests and 1,501 full-suite passes
  with six skipped using the temporary 1,200 MB test heap. Both debug
  assemblies, candidate invariants and agent framework checks passed.
  Unit tests exercise draft isolation and choice handling. Keyboard
  focus, contrast and candidate switching still need device checks.

## 2026-12-14 — One Vault queue for processing and actionable uploads

- HomeViewModel counted only live sessions and selected a separate
  actionable list from a banner. With three reviews and no active work,
  the ordinary queue looked empty.
- Merge the authoritative streams before applying the existing newest
  session policy. Count those same cards and remove the banner mode and
  fallback callout. Keep live verification recovery attached to the live
  stream before display deduplication. A failed or review card cannot
  itself start recovery, and a newer card cannot hide work from it.
- Java 17 checks passed with 19 focused tests, 1,501 full-suite passes
  and six skipped, both debug assemblies, candidate invariants and agent
  framework checks. The Compose fixture covers the real queue projection,
  tabs, heading and card callbacks. It does not exercise Room or prove
  timing across independent stream emissions.

## 2026-12-14 — Trace current upload and inference paths before cleanup

- The old README obscured the Vault queue and four-field review. README.md
  now explains upload, code confirmation, model setup, native inputs and
  the default-off gallery experiment. The gallery spec records this scope.
- OCREngineImpl uses EnhancedOCRHelper. The deprecated OCRHelper.kt had
  no app callers. In LlmRuntimeManager.kt only the unused private factory
  built MLCEngineReal. Removing both leaves native inference unchanged.
  The archive retains coupon-training_README_STANDARDIZED_PROCESS.md,
  byte-identical to the removed README_STANDARDIZED_PROCESS.md.
- Good coverage for repository cleanup. App reference checks, archive
  comparison, README links and candidate invariants passed. Historical
  mentions of MLCEngineReal do not demonstrate live inference. Verify
  native library compatibility separately on a fresh machine.

## 2026-12-14 — Preserve legacy coupon data across the PR 185 merge

- Incident/failure: A successful Room upgrade could erase saved confidence
  and offer text. The two version 8 exports have different columns.
- First loss: CouponDatabase.kt rebuilt coupons at 8→9 with constant `{}`
  confidence and omitted main's offerText. Version 7 lost offerText at 7→8.
- Root cause: The gallery projection assumed one physical layout per version.
- Why previous process missed it: Gallery's 8.json lacks both columns, so
  testing only that export cannot reveal either loss.
- Prevention added: Inspect columns before each rebuild. Copy confidence
  verbatim with a missing/null default. Archive non-null offers once by ID
  in legacy_coupon_offers. Install deletion cleanup after 12→13, the final
  coupons rebuild. Reinstall that trigger if a future migration rebuilds
  coupons, and check both individual and bulk deletion.
- Tests/evidence: MainVersion8MigrationTest uses main-v8.json from main
  1ae48ec9b and the gallery v7/v8 exports. It checks synthetic rows after
  Room reopens v23, including cashback description conversion and cleanup.
- Remaining prevention gap: Good coverage for these three layouts. Earlier
  lost data cannot be recreated. Future schema changes need a fixture from
  each lineage and a check that the archive still follows coupon deletion.

## 2026-12-14 — PR 185 store matching and scheduled reminders

### Shared redeem codes (4913839908)

- Incident/failure: A code shared across stores could overwrite another
  coupon and change its reminder.
- First loss: CouponRepositoryImpl.saveOrMergeCoupon fell back to the
  globally newest code after a store and description miss.
- Root cause: The global collision query omits store identity by design.
- Why previous process missed it: CouponRepositoryTest treated differing
  store names as a successful merge and mocked the database ordering.
- Prevention added: CouponDao filters by exact store and case-insensitive
  code before ordering. The repository checks nonblank store and reliable
  code. The global gallery veto is unchanged. CouponStoreDeduplicationTest
  exercises two Room rows and checks scheduling for the untouched store.
- Remaining prevention gap: Good coverage for shared codes. Spelling
  variants can create separate rows. Existing overwritten data still
  requires independent recovery.

### Targeted reminders (4913839920)

- Incident/failure: Scheduled three- and seven-day notices could be skipped
  while an unrelated coupon received a notification.
- First loss: CouponReminderWorker queried a 48-hour window before reading
  the scheduled coupon ID.
- Root cause: One query handled both targeted work and boot recovery.
- Why previous process missed it: CouponReminderWorkerTest passed no input
  and supplied a single nearby coupon.
- Prevention added: Load only the targeted row. Check its saved reminder
  time, lead and expiry. Reserve the sweep for work without an ID. The
  Android test checks notification identity, stale inputs and boot behavior.
- Remaining prevention gap: Good coverage of worker execution. Direct
  worker tests do not measure OS scheduling delays or simulate a reboot.

## 2026-12-14 — Field-label expiry tests on UTC runners

- Incident/failure: Validator Test Suite run 49342643664 failed three of
  1,509 debug tests. A local UTC replay reproduced the MakeMyTrip, BigBasket
  and OCR expiry contradiction failures.
- First loss: The assertions converted midnight in India to the preceding
  UTC calendar date.
- Root cause: ModelExpiryNormalizer uses Asia/Kolkata. The test fixtures
  and assertions implicitly used the host time zone for field labels.
- Why previous process missed it: The local Mac test environment matched
  the expected calendar date. No UTC replay covered that boundary.
- Prevention added: ScreenshotExtractionRegressionHarnessTest and the
  affected VisionEvidenceMergePolicyTest case now construct capture dates
  and read field-label expiries in Asia/Kolkata. The original expected dates
  and legacy merge helpers remain unchanged. All 31 tests in both classes
  passed in separate Java 17 UTC and Asia/Kolkata runs with zero skips.
- Remaining prevention gap: Good coverage for the reported failures.
  Repeat both zones for future field-label tests. Other date paths may
  use different contracts and need separate evidence.

## 2026-12-14 — Bound corpus test memory during manifest generation

- Incident/failure: Validator Test Suite run 49346465919 passed debug and
  exhausted the release worker heap while writing the device manifest.
- First loss: OriginalCorpusMetamorphicTest added each generated fixture
  to the report list, retaining every bitmap beyond its assertion block.
- Root cause: Robolectric 4.11.1's legacy bitmap recycle marks a flag.
  The list still held pixel storage, and file hashing allocated the entire
  file during manifest generation.
- Why previous process missed it: Local runs with a larger test heap passed.
  Even the default 512 MB release worker passed locally before the fix.
  An isolated 320 MB replay exposed the pressure earlier during generation.
- Prevention added: OriginalCorpusMetamorphicFixtureFactory now reports
  immutable metadata and streams SHA-256 in blocks. The harness recycles
  each bitmap in its own finally block and keeps only the metadata.
  Debug, release and the 320 MB release replay passed with identical hashes
  for the manifest, 12 derivatives and both seed controls against baseline.
- Remaining prevention gap: Good coverage for the current inputs. Larger
  individual transforms can still exceed the worker budget. Compare output
  hashes and rerun the constrained test when expanding the corpus.

## 2026-12-15 — Keep both training entry points without maintaining copies

- The root scripts duplicated four tools under coupon-training. Both web
  UIs import model helpers, so removing the root entry points would break
  callers. Update the shared implementations under coupon-training/scripts
  and coupon-training/data_collection/scripts.
- The root prepare_android_model.py, prepare_simplified_model.py and
  update_model_history.py delegate without changing the caller's working
  directory. process_india_coupons.py supplies its own root before the
  shared processor computes paths. Otherwise both entry points would
  silently process the same images and write to the same annotations.
- Good coverage for existing imports and CLI use. The synthetic tests in
  tests/test_training_script_entrypoints.py cover defaults, relative paths,
  pattern and asset generation, history appends and separate India inputs
  and outputs. Baseline comparisons normalized only generated timestamps.
  No real training or app assets were used. Keep wrappers and shared
  scripts together when packaging tools and test any new public helpers.

## 2026-12-15 — Separate identical India images across dataset splits

- Incident/failure: Fourteen SHA-256 image groups crossed split boundaries
  among 79 image-label pairs. Evaluation could include the same pixels
  used for training.
- First loss: india_model_training.py shuffled individual annotation rows
  before choosing split boundaries.
- Root cause: Different filenames can represent identical image bytes.
  Row identity alone could not keep those copies together.
- Why previous process missed it: Row counts and matching labels looked
  correct. They did not measure intersections of image hashes.
- Prevention added: Group by image bytes, allocate complete groups in
  deterministic order and seed training with source coverage where possible.
  Reject missing inputs, duplicate names and stale outputs before writing.
  Keep original and YOLO labels supported and the YAML paths portable.
- Tests/evidence: tests/test_india_training_split.py exercises both formats,
  traversal order, repeat runs and conflicts. Isolated regeneration matched
  all 79 pairs after relocating 37 pairs under reddit_india/training.
  Train, validation and test retain 55, 11 and 13 rows with 11, 5 and 6
  distinct image hashes, zero shared hashes and all seven sources in train.
- Remaining prevention gap: Good protection against identical files. Byte
  hashes do not detect all visual variants. Previous training included
  21 of 22 hashes, so these are not unseen examples for historical models.
  Use fresh independent data for claims about those models.

## 2026-12-15 — Keep desktop conversion inputs out of Android assets

- Files changed and why — Android packaged `models/india_coupon_model.onnx`
  and `test_images/{README.md,test_coupon.jpg}` from `app/src/main/assets`.
  The optimizer consumes ONNX on the desktop. Android references TFLite and
  its JSON config. The MiniCPM example JPG contained placeholder instructions.
- What changed — Preserve all three files byte for byte in
  `coupon-training/archive/india_coupon_model.onnx` and
  `archive/minicpm/test_images/`. In `coupon-training/scripts/optimize_model.py`
  resolve the default input relative to the script. Explicit input, output
  and quantization options stay unchanged. Keep native backend dependencies,
  Tesseract data, model metadata and runtime bindings.
- Quality and proof — Good for ARM64 debug packaging. Comparing freshly
  packaged APKs showed 119,096,811 bytes before and 94,878,998 after. Only
  these three assets disappeared (28,554,589 raw bytes, 24,217,381 compressed).
  All 45 other asset hashes matched. Incremental packaging left a large gap
  in the ZIP, so use fresh packages for size comparisons.
- Tests — Six CLI checks across three working directories with conversion
  stubbed, Python syntax, candidate invariants, Java 17 debug assembly and
  debug unit tests (1,503 passed, 6 skipped).
- Remaining risk and follow-up — External callers hardcoding the old path
  must switch to the archive. Check actual model conversion before retraining.
  Release size and device behavior were outside this packaging check.

## 2026-12-15 — Android release compatibility postmortem

- Incident and first loss — Release lint found nine errors despite passing
  debug checks. Reminder delivery reached a permission-sensitive call, model
  validation and the launch theme referenced APIs newer than minSdk 24, and
  verification depended on restricted WorkManager interfaces.
- Root cause and previous gap — A notification preference cannot establish
  runtime permission. Compilation against a current SDK also permitted newer
  platform calls and AndroidX internals. Debug tests alone did not run the
  release lint checks that flag those dependencies.
- Prevention — `CouponReminderWorker` checks notification permission on API
  33+ and handles revocation at delivery. `GemmaVisionNativeEngine` checks
  canonical file ancestry before touching the engine. The default and v27
  launch themes share a dark parent and keep the API 31 splash chain.
- Worker safety — `CandidateVerificationWorkScheduler` takes the first
  public tagged-work emission under its existing lock and awaits enqueue.
  `CandidateVerificationWorker` records retry intent at both owned decisions
  and uses the settled outcome for refresh and logging. Keep retries out of
  terminal reconciliation. Ownership loss and cancellation must not cancel
  another attempt's deadline or advance its sequence.
- Tests — The scheduler, recovery and crop submission tests use flow mocks.
  `CandidateVerificationWorkerMixedCropTest` exercises both retry causes,
  terminal review, cancellation and lost ownership. `GemmaStagedModelPathTest`
  checks files, directories, sibling prefixes, traversal and symlink escapes.
  `CouponReminderWorkerTest` adds denied permission and disabled preference
  cases alongside targeted and boot delivery.
- Quality and evidence — Good for local compatibility. Java 17 ran 53
  focused tests. Debug and release each passed 1,509 tests and skipped 6.
  Both debug packages, packaged style inspection, candidate invariants and
  whitespace checks passed. Release lint found zero errors and 424 warnings
  offline. The online comparison included 60 more version warnings. No
  suppressions or dependency changes were made.
- Remaining gap and follow-up — Keep release lint in release preparation.
  Run notification delivery and denial on a device and inspect actual
  launch appearance across OS versions. Packaging tests do not verify
  runtime permissions, native inference, signing or store readiness.

## 2026-12-15 — Rough outer-box recovery postmortem

- Incident and first loss — The five Moto diagnostics returned valid
  percentage hints but no measured proposal. Two had no qualifying joint
  rectangle and three had composite evidence. Deterministic processing
  already selected regions on all five. The 28.19-second mean describes
  extra diagnostic inference, not a production fallback invocation.
- Root cause — The detector searched outward first, which fits interior OCR
  components. An approximate outer edge can lie just outside its actual
  boundary. A qualifying distant panel then prevented nearer inward edges
  from competing. The prompt also told Gemma to ignore artwork even when
  it was part of the coupon.
- Why previous checks missed it — The earlier seed fixture lay inside its
  surface and the phone report omitted seed geometry. The synthetic nested
  example reproduced a measured enclosing panel instead of the near card.
  Original phone coordinates were unavailable, so the earlier individual
  misses cannot be attributed solely to this mechanism.
- Prevention — Only rough seeds rank the existing bounded inward and
  outward edge bands together. Require a unique nearest measured rectangle
  containing the hint center. Keep pixel closure, peer splitting, near-full
  exclusion, role evidence and all save gates. The shorter v2 prompt asks
  for the whole coupon. Phone diagnostics compare both scans on the same
  generated hint and log geometry and refinement time without a second call.
- Quality and evidence — 66 focused tests passed, covering oversized and
  undersized hints, equally near alternatives, neighboring and clipped
  surfaces, flat pixels, duplicate hints, closure, routing and parsing.
  Candidate invariants passed.
- Remaining prevention gap — Device timing and crop quality require an
  independent matched run. Compare valid calls and safety before claiming
  speed gains. A separate diagnostic seed cannot demonstrate recovery.
  Count recovery only when the resolver actually requests assistance and a
  new measured owned crop survives validation. Unseen evidence and rollout
  approval remain outstanding.

## 2026-12-15 — Rough-hint endpoint and response postmortem

- Incident and first loss — The first five-case Moto attempt at f1a0de85f
  stopped early. The first diagnostic response failed strict parsing and
  the second timed out. No generated hint coordinates were captured.
  In a separate geometry replay, the new ranking passed 19 of 35
  simulated hints but selected 16 incorrect rectangles, including two
  regressions where a horizontal control closed the box 37 pixels early.
- Root cause — Unquoted axis labels made the example invalid JSON. We do
  not know what the model generated or what caused the timeout. The
  independent pixel defect is reproducible. The side test skipped the
  corners and the long continuation probe diluted short rail extensions.
  Consequently disconnected button edges or nearby panels could qualify
  as a closed surface before the distance comparison.
- Why previous checks missed it — The test pinned the invalid prompt
  literally. Timing was recorded only after successful generation.
  Nested panels without internal controls did not exercise near-corner
  continuity. The earlier device diagnostics omitted coordinates.
- Prevention — Use a valid v2 shape with explicit null replacement. Time
  the generation attempt in a finally block and limit parser details to
  known categories. For rough hints only, check direct endpoint support
  on each side and reject paired rail continuation immediately beyond a
  closing edge before ranking. Preserve the existing pixel thresholds,
  OCR path, strict parser, one-call budget and closed save gates.
- Quality and evidence — In an external Robolectric replay on the five
  hash-checked original images, reference bounds were rounded to integer
  percentages and moved inward and outward by one, two and three points.
  All 35 simulated hints produced one proposal within two pixels of each
  reference side. The original outward-first search matched 18 and the
  previous joint search matched 19. The revised checks retained all 19
  and restored both regressions. Synthetic tests cover an inset button,
  short continuation, a disconnected gutter in both orientations and a
  true, low-contrast gradient. The default OCR behavior is unchanged.
- Remaining prevention gap — These five images share a layout family.
  Simulated hints measure boundary selection only. Matched native timings
  on valid generated responses, real fallback recovery, safety on unseen
  layouts and separate approval are still needed before rollout.

## 2026-12-15 — Measured classification without local evidence

- Incident — Two development controls each sent one measured region to
  Gemma and selected none. The recorded calls took 34,956 and 32,956 ms.
  A four-tile control selected all four after one 82,304 ms request.
- First loss — When no measured candidate had local evidence, routing
  substituted the entire measured list, then prepared and reserved Gemma.
- Root cause — A positive model answer alone cannot give an unowned
  surface a redemption area. The admission path did not distinguish an
  uncorroborated measured list from a useful classification request.
- Why previous checks missed it — A timeout test supplied no local offer
  or redemption action. It required inference even for a request that
  could never establish ownership. Device evidence lacked paired counts.
- Prevention — Before preparation, skip only nonempty measured lists
  with zero corroborated proposals, no complete unambiguous validated
  region and no current selection. Keep all geometry and OCR evidence.
  Counts, request flags and a fixed policy reason distinguish this exit
  from a failed call. Expiry alone still cannot prove redemption.
- Evidence — Before the change the offer plus expiry, form and primary
  restoration fixtures each tried to prepare Gemma. The timeout and gate
  denial fixtures now supply local redemption evidence. Controls cover rough
  recovery, mixed and already owned candidates, and corroborated grids.
- Remaining prevention gap — Device timing and natural recovery need
  independent checks. An avoided call says nothing about the speed of a
  request that still runs. Revisit this guard if ownership rules change.
  No save gate was opened.

## 2026-12-15 — Restore the last parseable rough layout request

- Incident — The revised request timed out after 150,284 ms in the
  first diagnostic. It supplied no usable seed coordinates. Earlier
  wording had parsed on five of five images but refined zero proposals.
- First loss — The native request returned no usable response before
  the deadline. Pixel refinement never received a hint.
- Root cause — Prompt wording had changed without matched native evidence
  of a benefit. The cause of the timeout is unproven. Health-check timing
  varied from 16,897 to 53,660 ms, and the queue measured zero waiting.
  The isolated skips of two uncorroborated requests are a routing gain
  and give no evidence of faster native generation.
- Why previous checks missed it — Tests checked fragments of the new text
  and used a supplied model response. Simulated boxes could exercise
  boundary selection even if the model never produced valid coordinates.
- Prevention — Restore the prompt file byte for byte from 3f0e569ff.
  Assert the exact rendered request, including the eight-array limit,
  at the adapter boundary. Retain the newer timing and geometry checks.
- Evidence — The adapter assertion reproduced a mismatch before the
  restoration. File comparison confirms only the rough wording changed.
- Remaining prevention gap — Ignoring artwork can yield an interior box.
  A parsed box is still only a hint and cannot replace measured closure.
  Native reliability, useful fallback recovery and timing on independent
  examples remain unproven. Automatic saving remains closed.

## 2026-12-15 — Ground rough coupon hints in the current screenshot

- Incident — All five development diagnostics returned the same
  10–90 percent rectangle. None produced a measured coupon. The
  26.869 second mean describes those earlier calls only.
- First loss — The response already ignored changes in coupon position
  before the original-pixel detector ran.
- Root cause — The request permitted arbitrary coordinates and offered
  no visible edge references specific to the current image. The model's
  internal reason for repeating a box remains unknown.
- Why previous checks missed it — Parsing a valid response and refining
  supplied coordinates exercised separate steps. Both could pass without
  the model choosing a visible edge.
- Prevention — Sample at most 120 original strips per axis, rank contrast
  peaks and place up to eight labels per axis outside the screenshot.
  The marked request only accepts its own printed integer choices on the
  correct axes. Sparse inputs keep the earlier unframed request. There
  is no second attempt. Pixel closure and ownership still decide admission.
- Evidence — Native graphics host replay generated frames before scoring.
  All 40 rounded reference sides were available across ten cards. The old
  repeated answer failed on all eight frames. Simulated nearest choices
  refined five individual cards and the popup within two pixels per side.
  The same tolerance held for all 35 synthetic geometry controls. All four
  grid cells failed rough closure with RECTANGLE_ONLY. An empty simulated
  form response gave no proposals. The grid normally follows measured
  classification and the popup normally skips inference.
- Remaining prevention gap — A real model can still choose unsuitable
  edges, and small or faint edges may be absent. The smaller image inside
  the frame may affect readability. Host simulation establishes neither
  model recovery nor latency. Independent unseen recovery and safety
  evidence are still needed before enabling automatic saving.

## 2026-12-15 — Limit layout decisions to measured coupon IDs

- Incident — Five earlier development diagnostics with printed edge
  labels took a mean of 113,317 ms per attempt and yielded no usable
  hints. Three exceeded the output limit and two returned invalid
  coordinates. On the same grid the measured ID request selected four
  viable cells, while the diagnostic coordinate request exceeded the
  output limit. The five images were already handled deterministically.
- First loss — Layout routing allowed coordinate generation without a
  measured candidate. Invalid responses failed before original-pixel
  refinement could establish any crop.
- Root cause — Providing valid edge choices could not guarantee that the
  model would produce a bounded array of coordinates. The production
  route spent a request on this unsupported assumption.
- Why previous checks missed it — Host replay supplied reference-derived
  choices. It verified marker availability and pixel refinement, while
  the model's ability to supply valid choices was still unknown.
- Prevention — With zero eligible IDs, preserve exclusions and skip
  before model setup and reservation. Only measured candidates can reach
  layout classification. Retain primary evidence on failed recovery,
  recheck closure, isolate the selected crop and leave conflicting OCR
  code readings for review. Keep historical leases and unmarked explicit
  diagnostic probes separate from production routing.
- Evidence — Both zero-ID regression cases reached preflight before this
  change. Host checks now cover the skipped request, measured admission
  and cancellation, invalid IDs, grid closure, a real selected crop with
  conflicting OCR doubles, and independent zero-write worker controls.
  Static checks reject production coordinate requests and reservations.
- Remaining prevention gap — A missed measurement still requires review.
  Removing one route establishes neither faster inference nor additional
  recoveries. Live selection, field accuracy on unseen images and genuine
  saves still need separate evidence. Automatic save gates remain closed.

## 2026-12-15 — Independent measurement of bordered tickets

- Incident — The development email ticket never reached isolated crop OCR.
  An all-letter token following an explicit code label could locate a
  redemption area without proving the token itself.
- First loss — The host replay with recorded Vision lines left one
  unowned card. It cut both sides of the ticket and had no corroborated
  role. Word input instead produced no eligible ID. The same pixels
  exposed both skips.
- Root cause — Axis-aligned scans missed opposing sloped borders. OCR
  word boxes could also combine a large discount and the smaller code
  into one reconstructed row.
- Why missed — Prior measured-ID tests started from known boxes. Line
  fixtures alone hid the difference between lines and word elements.
- Prevention — Only on those skips, measure connected gradient contours
  with real background margins. Require consistent opposing slopes,
  closed endpoints and no continuing rails, unique anchors and peer
  safety. Preserve word identities across text bands and require the
  same anchors to quarantine a prior card. Recheck the original after a
  positive complete ID decision. Only an isolated source crop reaches
  field review. Synthetic tests include tilted double borders, competing
  roles, clipped and continued edges, invalid decisions, changed pixels,
  cancellation and conflicting code readings.
- Remaining gap — Development pixels, recorded macOS Vision and a
  simulated classifier establish no live Android, unseen-layout,
  inference-time or save result. Both line and word replays selected
  one ticket (IoU 0.979). Local OCR misread the price prefix as a digit.
  The accepted role reading conflicted with a rejected currency reading,
  and the review policy returned CHECK_THIS without prefilling the
  amount. Grid selection stayed at four in one call. The popup and form
  stayed unselected. Unproven boundaries and exhausted budgets remain
  unresolved. Save gates are unchanged.

## 2026-12-15 — Attached dates and separate actions in gallery review

- Incident — A popup ended at its internal divider. A second offer
  had no outer frame around its panel, dated expiry and separate action.
  Neither reached crop verification.
- First loss — Candidate discovery left one short, uncorroborated
  modal in the first case and no eligible measured ID in the second.
  The model had no safe choice to classify.
- Root cause — The previous recovery required a redemption anchor
  inside one measured contour. An attached expiry alone cannot prove a
  code, and a separate button falls outside the offer panel.
- Why previous checks missed it — Bordered tickets, grids and ordinary
  expiry-only refusals did not exercise a verified physical join.
  Scripted review crops supplied the missing boundary in advance.
- Prevention — Initial gallery review can propose a unique extension
  with continuing rails and an attached date, or aligned offer and action
  components separated by one date. Require original-pixel closure, peer
  checks and a repeated measurement after an exact complete coupon ID
  decision. Preserve the previous layout on refusal. Test clipped peers,
  detached and ambiguous text, enclosing offers, wrong decisions and
  ineligible sessions. Only the selected crop can provide field evidence.
- Remaining prevention gap — The eight development images with recorded
  line and word OCR and simulated classification recovered both groups.
  The clipped detail layout stayed unresolved. The form stayed excluded,
  the grid kept four selections and the three single-card controls kept
  one each. These checks establish no Android OCR, live model, latency,
  unseen-layout or save outcome. The isolated Android probe projects
  review in memory with field-model inference unavailable. All automatic
  save gates remain closed.

## 2026-12-15 — Keep a separate panel out of ticket recovery

- Incident — The revision 8 Android probe selected the popup and grouped
  offer with one real layout decision each. Their model times were
  51,832 and 36,488 ms. Android found 18 and 17 crop spans. The popup
  lacked a confident code. The group lacked a confident offer, expiry
  and code. The grid yielded four clean crops without a model call and
  the form yielded none. The embedded ticket instead took 54,762 ms
  in layout with no model request and no selection.
- First loss — One uncorroborated upper panel remained. The lower
  ticket was never submitted for classification. The earlier probe
  recorded geometry and an ambiguity reason, without showing the exact
  prior kind and validation flags.
- Root cause — Previous recovery expected either no panel or shared
  anchors inside a weak card. An unrelated, disjoint panel met neither
  condition even when the ticket was independently measurable.
- Why previous checks missed it — Recorded desktop OCR produced a
  different layout. A replay using translated archived Android OCR
  and a simulated unvalidated upper card reproduces the refusal.
- Prevention — In eligible gallery review only, retain the unowned
  exclusion and require a separate closed ticket with its own offer,
  populated labeled code, distinct ID and clear padding. Confirm just
  that ID and repeat the measurement. Test competing redemption groups,
  clipping, changed measurements, refusals and restoration. The private
  probe reports prior origin, geometry, eligibility and role flags.
- Remaining prevention gap — Weak promotional text can create a search
  seed without classified offer and redemption evidence. The panel stays
  excluded in either case. Incomplete OCR may still miss a competing
  role or a required label. Simulated classification establishes no live
  recovery or performance gain. Device proof requires a separate run.
  The field model was unavailable by design in the probe. Neither clean
  crops nor prefill flags establish field accuracy or a saved coupon.
  Automatic saving stays closed.

## Vault lifecycle tickets

December 15, 2026 · [Product brief, revision 1](../superpowers/specs/2026-12-15-vault-ticket-states.md)

- **Incident/failure.** A later Active coupon or a result in Search or History
  lost the full ticket layout. Live uploads used an unrelated status card.
- **First loss.** HomeScreen selected index zero for Active and no featured
  index for other lists, before WalletStack rendered any coupons.
- **Root cause.** CouponCard tied its Vault layout to that position and a
  compact flag. CouponUiMapper also rejected short offers by length.
- **Why previous process missed it.** Queue tests covered counts and recovery
  callbacks. Mapper tests covered long offers. Neither exercised the same
  ticket at different list positions with a short offer and a masked code.
- **Prevention added.** HomeScreen and WalletStack now keep sort controls
  ahead of the list. CouponCard delegates all Vault rows to VaultTicket.
  CouponCardModel, CouponUiMapper and strings.xml carry real terms, local
  calendar expiry and lifecycle labels. Used takes precedence over expiry.
  There is no time of use. Weak codes direct users to check the details.
  Only live sessions receive the empty ticket. The queue policy still
  determines Open and Retry. No save, extraction or eligibility rules changed.
- **Tests and evidence.** CouponUiMapperTest covers date and offer boundaries.
  Java 17 passed 17 focused tests, 1,506 full-suite tests with six skips and
  both debug assemblies. HomeRecoveryComposeTest and VaultTicketComposeTest
  cover live status, recovery, second and filtered rows, menu actions, timed
  reveal and synthetic screenshots for light, dark and enlarged type.
- **Remaining prevention gap.** Good source coverage. The Developer compiled
  the Android tests. Tester still needs to run them independently, inspect
  the captures and check real scrolling, search, sorting and navigation.

### Dark queue label follow-up, December 15, 2026

- **Incident/failure.** The first Moto run on e5d4a6067 passed all nine
  synthetic Compose tests. Its dark live ticket screenshot still showed
  black “Extracting coupon” text against #141414.
- **First loss.** CandidateSessionCard in HomeScreen.kt placed the live
  status directly on the background without choosing a foreground.
- **Root cause.** Text inherited a black content color in the fixture.
  The background alone did not supply its matching text color.
- **Why previous process missed it.** The assertions found the label in
  the semantics tree but did not measure its contrast. Inspection of the
  generated PNG exposed the issue.
- **Prevention added.** Use the theme’s onBackground color explicitly for
  the live label. The default dark palette gives 17.2:1 calculated contrast
  and the light palette gives 16.6:1. Queue actions and live announcements
  are unchanged.
- **Tests and evidence.** Java 17 passed the 17 focused tests, 1,506 full
  suite tests with six skips and both debug assemblies after the fix.
- **Remaining prevention gap.** Good source coverage. Tester must rerun the
  corrected commit and inspect both live screenshots for legibility.

### History introduction and expired palette, December 15, 2026

[Product brief, revision 2](../superpowers/specs/2026-12-15-vault-ticket-states.md)

- **Incident/failure.** The phone capture showed a crowded History
  introduction and a gray expired ticket with the same badge as Active.
- **First loss.** HomeScreen.kt applied only 8 dp below the History
  introduction. VaultTicket.kt reused the used stub gray and cream chip.
- **Root cause.** The heading shared one vertical inset and status colors
  only distinguished the fills. The expired state needed its own palette.
- **Why previous process missed it.** The earlier tests checked labels and
  actions on isolated tickets. They did not check status colors or spacing
  between the heading and the first ticket on the actual screen.
- **Prevention added.** Keep the top inset at 8 dp and give History 20 dp
  below its introduction outside Search. Only Expired gets a navy body
  and stub, rose badge, lighter secondary text and softer artwork. The
  computed minimum supporting text contrast over the contour is 4.89:1.
- **Tests and evidence.** VaultTicketComposeTest checks rendered colors
  in both themes and protects Active, Used and Loading. Java 17 passed 17
  focused tests, 1,506 full-suite tests with six skips and both debug builds.
- **Remaining prevention gap.** Good source coverage. Tester must run the
  new checks on the phone and compare the History spacing with the prior
  capture. Color assertions alone cannot prove the entire layout.

### Vault design system alignment, December 15, 2026

[Product brief, revision 3](../superpowers/specs/2026-12-15-vault-ticket-states.md)

- **Incident/failure.** Expired tickets introduced a blue cast in the
  black theme. All states had square outer corners.
- **First loss.** VaultTicket.kt supplied local colors and a rectangular
  path. WalletStack.kt supplied a fixed white menu icon.
- **Root cause.** The reference guided the ticket geometry and palette
  without checking the existing BrandShapes and BrandColors contracts.
- **Why previous process missed it.** The previous screenshot assertions
  enshrined the same literal colors as the renderer. They never checked
  outer corners or menu visibility against either shared palette.
- **Prevention added.** Apply the CouponCard radius to the outer corners,
  keep the seam square and draw both cuts. Use neutral theme surfaces,
  pill badges, a Divider contour and outline, a Stroke seam and OnSurface
  menu icons. The minimum calculated contrast over the contour is 5.43:1
  for supporting text and 10.94:1 for the icon.
- **Tests and evidence.** VaultTicketComposeTest now samples the rendered
  fills, badges, text, menu, corners and notches against independent
  light and dark theme expectations. Java 17 passed 17 focused tests,
  1,506 full-suite tests with six skips and both debug assemblies.
- **Remaining prevention gap.** Good source coverage. Tester still needs
  to inspect the phone captures in both themes. Separate audit findings
  remain outside this change. OnboardingScreen.kt line 307 uses a 15 dp
  demo ticket. CouponDetailScreen.kt line 441 uses an 18 dp offer shape.
  SettingsScreen.kt line 528 uses custom green for the ready state.
  ExtractionDashboard.kt lines 153, 162 and 218 use custom result colors.

### Android design system and typography

[Product brief, revision 1](../superpowers/specs/2026-12-15-design-system-audit.md) · December 15, 2026

- **Incident/failure.** A coupon changed typeface and corner radius across
  onboarding, Details and Vault. Scanner controls could disappear on white.
- **First loss.** BrandTypography.DisplayHero selected a second family.
  Legacy XML inherited system defaults or forced monospace. Local shapes,
  text styles and tints bypassed the shared roles, including a white
  shutter glyph on the dark theme's white primary button.
- **Root cause.** Screens supplied their own versions of the same visual
  roles. Camera and photo controls assumed a dark background even where
  arbitrary image content could show through.
- **Why previous process missed it.** The last review verified Vault only.
  It did not compare legacy and Compose typography or exercise media
  controls against bright images.
- **Prevention added.** Use bundled DM Sans, weight and size for hierarchy,
  0.1 and 0.2 sp tracking for medium and small labels, and equivalent XML
  spacing in em. Use shared card, input and pill shapes. Pair controls
  with their theme foregrounds and put media text over a strong scrim.
  Preserve crop outlines, readiness decisions and dashboard thresholds.
- **Tests and evidence.** Java 17 passed 17 focused tests and 1,506 tests
  in the full debug suite with six skips. Both debug APKs assembled.
  Checked 30 XML theme and text styles. The minimum calculated contrast
  across 44 selected theme pairs was 5.44:1. White text over the preview
  scrim on white measured 13.58:1 by calculation.
- **Remaining prevention gap.** Source coverage is good. Independent
  device checks must run DesignSystemAuditComposeTest in both themes,
  inspect the 1.6× type sample, fallback glyphs and bright and dark
  overlays. Synthetic images cannot prove live camera visibility on
  every scene or glyph coverage on older Android releases.

### Android typography checks on the phone, December 15, 2026

[Design system brief, revision 1](../superpowers/specs/2026-12-15-design-system-audit.md)

- **Incident/failure.** The first independent phone pass succeeded on
  10 of 11 checks. DesignSystemAuditComposeTest rejected “Active 4”.
- **First loss.** The layout assertion used hasVisualOverflow on the
  semantics result of a horizontally scrolling tab.
- **Root cause.** The reported paragraph used an unbounded width of
  2,147,483,648 px. The actual line occupied 120.15 of 122 px and all
  39 px of measured height. At 1.6× the line occupied 190.25 of 192 px.
  Both images showed the complete label.
- **Why previous process missed it.** JVM and build checks cannot measure
  real Android text. The test stopped before writing the first capture.
- **Prevention added.** Save captures before assertions. Verify complete
  content, no ellipses, no line limit overflow and every line's positive
  width and height within the measured box. Allow no pixel tolerance.
- **Tests and evidence.** Both isolated phone tests passed with 18
  synthetic captures across light and dark. Java 17 passed 17 focused
  tests and 1,506 full-suite tests with six skips. Both debug assemblies
  and whitespace checks passed. Production rendering stayed unchanged.
- **Remaining prevention gap.** This checks the sampled labels at two
  sizes on one phone. Other scripts and devices can differ.

### Vault perforations and redeem code sizing, December 15, 2026

[Product brief, revision 4](../superpowers/specs/2026-12-15-vault-ticket-states.md)

- **Incident/failure.** The painted seam hid the wallet background and
  the 48 dp redeem section crowded the code under a 146 dp offer.
- **First loss.** VaultTicket drew a dashed line on top of two filled
  pieces. The stub and its reveal target each requested a 48 dp minimum.
- **Root cause.** The side notches were cut from the clip, but the small
  openings had no geometry. The code section ignored the measured offer.
- **Why previous process missed it.** Existing captures had a uniform
  background and checked the side notches, colors and text. They did
  not check the small openings, height ratio or taps near both edges.
- **Prevention added.** Clip matching halves of 4 dp circles through
  all ticket layers. Distribute the holes about 8 dp apart and rotate
  the lower edge with the Used stub. Size the stub from the measured
  offer divided by the golden ratio. Cap the proportional calculation
  at 200 dp of offer height and allow wrapped code to grow further.
  Pass the minimum height through to the centered reveal target.
- **Tests and evidence.** Java 17 passed 17 focused tests and 1,506
  full-suite tests with six skips. Debug and instrumentation APKs built.
  VaultTicketComposeTest now checks both edges against a two-color
  background, the opaque bridges, the ratio without tilt or gap, both
  tap locations and clearance below a wrapped Used code at 1.6× type.
- **Remaining prevention gap.** Independent phone execution and visual
  inspection are pending. Density and rotation can affect antialiasing
  at the rims. The pixel checks sample the openings and bridges inside
  those boundaries.

### Vault search and optional model setup, December 15, 2026

[Product brief, revision 1](../superpowers/specs/2026-12-15-vault-search-model-setup.md) · [Screen inventory](ui-state-matrix.md#android-screen-inventory-december-15-2026)

- **Incident/failure.** Search occupied a separate row and empty results
  could blame filters even with none applied. Adding a model could end
  without feedback or leave installation and readiness unclear.
- **First loss.** HomeScreen rendered the second search entry and reused
  one empty branch. The setup launchers dropped null picker results,
  and the panels lacked a safe mapping from setup outcomes to actions.
- **Root cause.** The UI conflated empty scopes, queries and filters.
  Model setup mixed file presence, selection and device health, and a
  missing browser could interrupt the terms dialog.
- **Why previous process missed it.** Ticket rendering and management
  tests did not exercise search transitions, cancelled pickers, denied
  browser launches or how a failed health check appears in settings.
- **Prevention added.** Keep one Home search owner and preserve its
  origin. Render distinct empty actions. Convert setup outcomes to
  app-authored messages with retry, alternative file or device check.
  Keep terms acceptance independent of opening the model page.
- **Tests and evidence.** Java 17 passed 23 focused tests and 1,510
  full-suite tests with six skips. Debug and instrumentation APKs built.
  VaultSearchComposeTest and ModelSetupComposeTest exercise production
  controls with synthetic callbacks and save screenshots in target cache.
- **Remaining prevention gap.** Independent device execution is pending.
  Synthetic states cannot prove provider behavior, model compatibility
  or an actual transfer. Manager messages can change, so unfamiliar
  failures use generic recovery. The inventory records the remaining
  missing-record, analytics, capture and external-entry gaps.

### Screen state recovery, December 15, 2026

[Product brief, revision 1](../superpowers/specs/2026-12-15-screen-state-recovery.md) · [All 25 destinations](ui-state-matrix.md#android-screen-inventory-december-15-2026)

- **Incident/failure.** A missing coupon deep link left the phone spinning.
  Vault could appear empty during startup. Several file, camera, sharing
  and settings failures ended silently or with a short-lived toast.
  Batch screens could navigate or report success before work finished.
- **First loss.** HomeViewModel seeded the collection with an empty list.
  DetailViewModel used null both before and after a missing lookup.
  Picker and shared-entry callbacks discarded missing results. Individual
  previews acquired camera resources outside their error handlers.
- **Root cause.** Presentation did not separate loading, absence, failure
  and completion. The screen could lose the result or outlive the camera
  attempt that produced it. Restoring an action can repeat a write.
- **Why previous process missed it.** Happy-path rendering checked populated
  data and models. It missed a deleted ID, blocked providers, delayed frames
  after disposal, rapid taps and the interval before a batch save completes.
- **Prevention added.** Home, Details, Analytics and policy screens use
  ScreenRecovery to track reads. Retry restarts failed reads. Vault startup
  reconciliation runs once. Settings shows backup, notification and cleanup
  outcomes. A chooser retry cannot itself restore data. MainActivity, Scanner,
  Batch scanner and Unified upload provide safe feedback on failed or partial
  input. CameraRecovery scopes use cases to each preview. Smart, QR, scanner
  and unified capture expose permission, binding and capture recovery.
  Failed saves direct users to inspect the Vault. A batch may already have
  written some coupons. Claim, extraction, QR save and repository policies
  are unchanged.
- **Tests and evidence.** Java 17 passed 27 focused tests and 1,522 full-suite
  tests with six skips. Both debug APKs built. Candidate invariants, the
  registration inventory and diff checks passed. ScreenRecoveryTest exercises
  read failures, cancellation, shared intake, preparation, duplicate taps,
  QR restoration and late frame release.
- **Remaining prevention gap.** Quality is good at the presentation boundary.
  Independent phone verification of ScreenRecoveryComposeTest and
  CameraRecoveryComposeTest is pending. Synthetic callbacks cannot prove
  every camera or provider combination. Upstream failures returned as
  consistent empty data remain indistinguishable from genuinely empty reads.
  Keep real restores and uncertain writes out of recovery testing.

### Recovery callback corrections, December 15, 2026

[Product brief, revision 2](../superpowers/specs/2026-12-15-screen-state-recovery.md) · [Screen inventory](ui-state-matrix.md#android-screen-inventory-december-15-2026)

- **Incident/failure.** Independent review found delayed smart camera results,
  empty Android shares and unreadable batch metadata could still bypass the
  intended feedback. All 22 phone checks on the preceding commit passed.
- **First loss.** The two smart camera view models accepted results after
  a preview had ended. MainActivity lost the share action when the owner
  returned None. The batch picker guarded launch but missed provider errors
  while reading the selected files.
- **Root cause.** The active preview did not own every photo, crop and text
  observation. The delivery and picker boundaries did not carry enough
  context to distinguish missing input from an ordinary launch or dismissal.
- **Why previous process missed it.** The earlier checks used simulated
  frame disposal and chooser launch failures. They did not delay the actual
  saved-photo callbacks, replace an analyzer during a crop, distinguish an
  empty share or inject a failure halfway through reading a batch.
- **Prevention added.** SmartCamera and SmartCapture invalidate pending work
  before navigation. Each preview owns its analyzer observations, and a
  replacement drops stale callbacks, crop fallbacks and errors. MainActivity
  retains the share kind while awaiting the existing owner. Batch selection
  propagates provider failures and cancellation. Only a fresh picker result
  can replace the selection after an access error.
- **Tests and evidence.** Java 17 passed 22 focused tests and 1,529 full-suite
  tests with six skips. Debug and instrumentation builds, candidate invariants
  and diff checks passed. CameraOwnershipTest delays actual camera callbacks
  and crop completions. BatchSelectedImageManagerTest uses a provider that
  denies, rejects or cancels metadata access. ScreenRecoveryTest checks
  empty shares and ordinary launches separately.
- **Remaining prevention gap.** Quality is good at the tested boundaries.
  Independent phone verification of this correction remains pending.
  Synthetic delays and provider failures cannot cover all device timing.

### Extraction motion and decorative card edges, December 15, 2026

- **Incident/failure.** The blank Queue ticket gave little sense of what
  the app was reading. Upload used a separate progress bar. Heavy outlines
  and raised examples competed with interactive controls.
- **First loss.** VaultTicket skipped both content slots while loading.
  CouponReadingScreen had no field layout. Individual panels reused
  control outlines or local elevation for decoration.
- **Root cause.** The loading state lacked a presentation shared with
  uploads and an explicit condition for motion. Card edges shared styling
  with controls that need higher contrast.
- **Why previous process missed it.** Earlier tests checked still images,
  ticket geometry and actions. A blank ticket could pass them. They never
  compared frames or exercised a change in the motion setting.
- **Prevention added.** One draw-time phase crosses the five field masks
  per live ticket. The status owns the polite announcement. Background
  handoff, paused screens and zero animation scale leave static masks.
  Decorative edges use 8% foreground opacity. Only raised onboarding
  examples use the new 2 dp elevation. The ticket path still cuts holes
  through both halves. Control, warning and selection roles are unchanged.
- **Tests and evidence.** Tester passed 24 recovery phone tests on the
  previous commit 5ccb4110. For revision 5, Java 17 passed eight focused
  and 1,529 full-suite tests with six skips. The debug and Android test
  builds, candidate invariants and diff checks passed. The new controlled
  clock tests compare 32 frames per theme at 48 ms intervals, check each
  mask and stationary surroundings, and exercise the foreground deadline,
  larger text, motion settings, lifecycle and actions.
- **Remaining prevention gap.** Host checks cover build and regression
  safety. The new animation still needs independent phone playback and
  visual acceptance. Frame comparisons alone cannot establish smoothness
  under real extraction load. No processing or save policy changed.

### Vault startup correction, December 15, 2026

- **Incident/failure.** The installed 54de817a build crashed entering the
  Vault on the phone. The separate QA build reproduced the same SlotTable
  exception after skipping onboarding. The orchestrator restored the
  working main app.
- **First loss.** HomeScreen returned from an inline Column while loading
  or showing a read failure. Scaffold could fail before the first saved
  collection appeared. Batch save feedback had the same defect.
- **Root cause.** In the debug bytecode both paths opened five replaceable
  groups and closed six. The early exit and shared layout cleanup closed
  an extra group. The separate shared reading branch was balanced.
- **Why previous process missed it.** Isolated controls and state tests
  never launched MainActivity with onboarding complete. The header alone
  cannot prove the content composed.
- **Prevention added.** Use mutually exclusive branches in Home and Batch
  Scanner. Preserve file feedback, save priority and shared reading. The new
  MainActivityStartupTest guards the exact isolated QA package, restores
  the onboarding preference and requires resolved tabs and content through
  recreation, relaunch and a round trip to an unavailable coupon.
- **Tests and evidence.** Traversing compiled debug paths with javap after
  the change showed four opens and four closes for Home reading and batch
  save feedback, eight of each for shared reading. Java 17 passed 18 focused
  and 1,529 full-suite tests with six skips. Both debug assemblies, candidate
  invariants and diff checks passed.
- **Remaining prevention gap.** The generated paths are balanced. Independent
  phone startup proof remains pending. Hilt instrumentation substitutes the
  application and initializes a test WorkManager, so retain a separate
  installed-app launch check. No coupon or processing rules changed.

## 2026-12-15 — Vault and measured recovery integration

The UI and extraction fixes reached separate local branches. The [integration brief](../superpowers/specs/2026-12-15-vault-gemma-integration.md) joins the Vault startup correction with measured recovery revision 9. Keep dark launch styling in the shared parent, light navigation flags in qualified resources and DM Sans on the application styles. File comparisons against both parents protect the two histories. All 39 focused Java 17 tests passed. The full debug suite passed 1,566 tests and skipped six. Both debug assemblies and candidate invariants passed with all three automatic save flags off. The Android launch test was compiled. Live launch, recognition timing and reviewed saves on this combined build remain unverified.

## 2026-12-15 — Grounded amount review on the integrated Vault build

- **Incident.** Seven measured gallery crops across five recorded layouts had only two exact offer prefills per OCR stream. Four wrong offer defaults appeared with word boxes and two with earlier Android line boxes. The fifth screenshot had no selected crop.
- **First loss.** `CandidateCropExtractionService.focusedReview` rejected multiple numbers, fused currency and line breaks before isolating the amount. The review policy could still present the parser's added symbol or a misread prefix as strong.
- **Cause.** The old trigger needed a rejected parser currency and the exact accepted offer in one line. A generic pointer also accepted an orphan price reading without its raw span join.
- **Why missed.** Earlier tests covered typed suggestions and layout ownership separately. They did not compare the actual review draft with measured multi-line crops before a user supplied corrections.
- **Prevention.** `CandidateReviewAmountResolver` localizes at most two price words in one aligned offer. Every disputed slot must pass the original ink test and both scaled digit reads. `CandidateFieldReviewPolicy` withholds conflicting price defaults and exposes only joined rereads for confirmation. Raw evidence, trust, layout and save gates stay unchanged. The new opt-in gallery replay freezes both projections and code choices before simulated answers, then verifies Room values, invalid requests and idempotency.
- **Remaining gap.** Existing development inputs, recorded Android geometry, host Tesseract and simulated review cannot establish live accuracy or latency. Mac word boxes yielded four exact suggestions and two unchanged correct percentage defaults with no wrong offer defaults. Earlier Android lines yielded no price suggestions and two correct defaults. Two store fragments still differed in each stream. The word replay required five manual edits and the line replay eleven. Each stream separately produced seven exact simulated saves and seven stable retries. No auto-save or new device proof.
- **Checks.** All 52 focused Java 17 checks passed. The full suite had 1,574 passes and seven skips, including the opt-in replay executed separately. Both debug assemblies, candidate invariants and whitespace checks passed. For replay, set `GALLERY_FIVE_INPUT` to the externally hash-verified private fixture folder, `GALLERY_FIVE_OUTPUT` to a fresh private folder and `GALLERY_FIVE_TESSERACT` to a local Tesseract CLI using the app language data. Run `GalleryFiveReviewedReplayTest` with fresh test outputs.

## 2026-12-15 — Withhold incomplete merchant defaults in review

- **Incident.** The five-layout development replay showed two wrong strong store defaults per OCR stream. A logo token and a service or minimum-order word reached the editable draft as merchant names.
- **First loss.** The review policy kept the accepted store fragment when it did not match the entire caption above the discount.
- **Cause.** The previous caption check handled case differences only. A word's presence inside a crop did not establish that it was the whole name.
- **Why missed.** Prior layout tests checked ownership and earlier price tests measured offer recovery. Simulated user corrections could hide incorrect original store defaults.
- **Prevention.** `CandidateFieldReviewPolicy` joins the accepted store to a unique raw OCR record by session, candidate and span IDs. It withholds incomplete names and can show a single printed same-row caption as a typing hint. Policy tests cover stale evidence, ambiguous captions, actions and missing punctuation. `GalleryFiveReviewedReplayTest` counts using a store placeholder as typing.
- **Remaining gap.** Word-level development OCR yielded four exact store prefills, two exact hints and one blank. The archived lines yielded four exact prefills and three blanks. Neither had a wrong store prefill or hint. This cannot infer missing spelling or establish live recognition on a new device. The same seven simulated reviews and retries succeeded in each stream. All other fields and crop bytes matched the baseline. No save gate changed.
- **Checks.** The 56 focused tests passed. The full Java 17 suite passed 1,578 tests and skipped seven, including the opt-in replay run separately. Both debug assemblies, candidate invariants and whitespace checks passed.

## 2026-12-15 — Reduce repeated boundary work before Gemma

- **Incident.** Gallery measurement spent much of the five-layout host replay on one multi-band image. A single eligible crop still used the longer batch prompt.
- **First loss.** The detector sorted RGB values for every candidate perimeter, then the verifier repeated that work for each surviving closure and read redundant adjacent pixels.
- **Cause.** The code built boxed lists to find an upper median and computed the maximum step when the decision needed only one qualifying step per sampled position. It also evaluated later edges after the first rejection.
- **Why missed.** Earlier checks tracked selected regions and whole inference time. They could not separate measurement costs from classification or count redundant reads.
- **Prevention.** Per-ring histograms preserve the sorted channel rank. Primitive strips use the same strict majority. Closure stops across an edge once supported, still visits each position along it, and preserves the first failure and exact spans. Tests check both strides, thresholds, clipping, dimming and pixel reads. The R1 v3 prompt shrank from 664 to 432 characters without hints and from 757 to 475 with OCR.
- **Remaining gap.** Three paired host runs on five development screenshots and two recorded OCR feeds produced identical layout results apart from timing. The median total fell from 12,054 to 5,003 ms, mostly on the multi-band case. One negative control rose from 56 to 82 ms on the line feed. Simulated classification cannot establish native Gemma behavior, phone latency or performance on new screenshots. All save gates remain unchanged.
- **Checks.** All 63 focused tests passed. Java 17 passed 1,587 tests with seven skips and built both debug APKs. The separate opt-in run repeated seven exact simulated reviewed saves and retries per stream with identical crops, projections and edit records. Candidate invariants and whitespace checks passed.

## 2026-12-15 — Close the gap between live layout diagnostics and reviewed saves

- **Incident.** The five development screenshots had separate evidence for phone measurement and host review. Neither established whether Android workers carried real model output into persisted review and safe retries.
- **First loss.** The phone probe stopped after crop diagnostics. The host replay replaced field inference at the crop boundary.
- **Cause.** Neither harness exercised the real scheduler, review projection and database on the same input with the active model.
- **Why missed.** Matching geometry or an exact simulated correction could mask a missing review, incorrect default or replay that overwrites edits.
- **Prevention.** The opt-in Android probe guards a separate user-0 debug target, verifies the private inputs and model, checks the empty database and closed gates, and invokes real gallery workers. It records field availability and stage events before matching measured crops to sealed reference geometry. It separates simulated confirmations and edits from machine accuracy and checks readback, priority retention and stable IDs on retry.
- **Remaining gap.** Java 17 passed 50 focused tests and 1,587 full tests with seven skips. Both debug assemblies, candidate invariants and whitespace checks passed. The live run requires separate Tester evidence. Room stage events do not measure native token counts. Simulated choices and timestamps on known inputs cannot establish autonomous save quality or fresh-case recovery.

### Separate unresolved gallery area after reviewed saving — R13

- Incident / failure — The isolated R12 phone run saved seven exact coupons using simulated reviewer input and preserved edited rows on retry. One upload stayed in the queue because a distinct upper panel remained unresolved. This is development evidence on known inputs.
- First loss — Once the owned crop was saved, Home counted zero editable drafts and offered only Retry.
- Root cause — Home did not distinguish a separate unowned region from a failed extraction. The existing user rejection transaction was unreachable in that state.
- Why previous checks missed it — Earlier proofs checked individual saves and replay, without checking final queue settlement when a saved coupon had a separate ambiguous peer.
- Prevention added — Home can show one disjoint area on its own aligned source. Skipping requires a visible highlight and explicit user confirmation. The transaction checks the current source, revision, identity, ownership, geometry, evidence, counters and leases again before calling the existing rejection use case. Room tests cover stale state, cancellation, overlap, conflicting evidence, replay and preservation of edits. The private five-case test gates simulated rejection on the sealed area after projection freeze and verifies terminal queue visibility. The Compose test checks preview failure, cancel and confirmation separately.
- Remaining prevention gap — Additional unresolved peers and missing or unaligned sources retain existing recovery actions. A real person has not assessed the highlighted area. Host checks cannot establish phone rendering or repeatable model results. All automatic-save gates remain closed.
- Evidence — 25 focused host tests passed. The full Java 17 debug suite passed 1,594 tests with seven skips. Both debug assemblies, candidate invariants and whitespace passed. Device proof belongs to independent verification of this revision.

### Single-crop layout schema diagnostics — R14

- Incident / failure — The R13 phone check completed a native response for one measured crop but failed before ownership. This case did not reach crop review. The separate synthetic Compose confirmation check passed.
- First loss — The measured classification boundary returned an argument error with no usable decision. The observed response length cannot identify which check failed or prove a prompt change caused it.
- Root cause — The compact single-ID request left mandatory keys implicit. Different schema refusals shared one generic diagnostic, preventing a safe diagnosis without retaining generated content.
- Why previous checks missed it — Earlier host tests used model doubles and accepted responses. A successful prior phone run did not establish repeatability or verify refusal telemetry.
- Prevention added — Require the five keys explicitly, keep the ID once, and describe the tri-state role, independent quoted edges and both boolean flags. Existing v3 checks report bounded enum reasons through the failed reservation and inference diagnostic. Negative tests cover each missing key, extra keys, wrong types, unknown or duplicate IDs and restoration of the previous unowned regions. The multi-ID prompt stays unchanged.
- Remaining prevention gap — The prompt cannot guarantee model compliance or establish better latency. Keep the same one-shot request, existing refusal behavior and closed automatic-save gates. Independent phone verification remains necessary.
- Evidence — The compiled single-ID request measured 516 characters and 559 with the local OCR hint. Java 17 passed 65 focused tests and 1,595 full-suite debug unit tests with seven skips. Both debug assemblies, candidate invariants and whitespace passed locally.

### Restore the shared Gemma layout request — R15

- Incident / failure — All three single-crop model calls on the R14 phone run failed before review on previously accepted development layouts.
- First loss — The strict v3 boundary refused one invalid completeness value and two invalid role types. No inferred ownership or fallback save was permitted.
- Root cause — The specialized single-crop request changed the instructions and placeholders sent to the model. The resulting values violated the existing response contract. The evidence cannot isolate which wording affected generation.
- Why previous checks missed it — Host checks covered prompt contents and parsed controlled responses. They could not establish model compliance or repeatability on Android.
- Prevention added — Restore the shared request byte for byte from 27b22de7b and pin the full single- and multi-ID outputs with and without OCR hints. Preserve R11 scan improvements, R13 explicit queue confirmation and R14 schema diagnostics.
- Remaining prevention gap — The shared request is longer. Prior development results cannot establish repeatability, latency or unseen recovery on the integrated build. Keep all automatic-save gates closed pending separate evidence.
- Evidence — 66 focused tests passed. The Java 17 suite passed 1,596 tests with seven skips. Both debug assemblies, candidate invariants, whitespace and prompt blob equality passed in the implementation worktree. Independent device verification is separate.

### Canonical source identity for the last gallery area — R16

- Incident / failure — The R15 phone run saved seven exact coupons with simulated reviews and preserved edits on retry, but a remaining area was unavailable after one save. The phone’s actual reason is unknown.
- First loss — A host reproduction using Room and the real source store showed that the projection rejected the readable, aligned source only when the private files root was an alias. The direct root succeeded with the same bytes.
- Root cause — Staging records the configured path. Reading returns the canonical path. Comparing their URI strings rejected valid aliases of the same private file.
- Why previous checks missed it — The source mock always returned the supplied URI. A Compose test exercised an already available projection.
- Prevention added — The source store verifies both the staged and canonical forms against the expected original and normalized filenames under this session. Every child must resolve to its exact expected location. Keep the displayed stored identity and recheck the source, alignment, hash, peers and session in the confirmation transaction.
- Remaining prevention gap — A simulated root alias demonstrates a reproducible host defect. The phone’s path and full live settlement still require independent evidence. All save gates remain unchanged.
- Evidence — Before the fix only the alias failed, on both synthetic and existing development inputs. Afterward each run passed 29 focused tests. Java 17 passed 1,599 full-suite tests with seven skips. Both debug assemblies, candidate invariants and whitespace passed locally.

### Deferred field preparation · 15 December 2026

- Incident / failure — A measured phone run logged 29 ms of warm field preparation on four deterministic crops. All four later reported NOT_NEEDED. Preparing a cold process can also start a native health probe.
- First loss — The scheduler placed preparation ahead of the first ordinary crop and recovery jobs between siblings, before OCR could decide whether any visual evidence was needed.
- Root cause — Preparing the whole lane made candidate availability stand in for actual visual demand.
- Why previous checks missed it — Scheduler tests expected preparation and the restart mock only registered work appended after the first request. Crop tests counted verifier calls independently of worker preparation.
- Prevention added — Schedule only serial candidates. Check ownership and renew the attempt deadline before preparation on demand, then recheck ownership before visual verification. Reuse the original durable one-shot stages, preserve queued workers, bound recovery to eligible later siblings, and keep the verifier's own admission checks. Test the initial and appended requests during restart.
- Remaining prevention gap — Synthetic host controls cover worker routing, Room and gate behavior. They do not measure cold-device latency, native compatibility or alternate models. Layout and hybrid verification retain their own admission rules. All automatic-save gates remain unchanged.
- Evidence — In the Room grid replay, four deterministic crops triggered zero health or field calls. When two later crops needed visual evidence they shared one preparation and received two checks. Both scenarios wrote zero coupons. The 51 focused tests and the Java 17 suite passed with seven full-suite skips. Both debug assemblies, candidate invariants and whitespace checks passed locally.

### Private LiteRT-LM image transport · 15 December 2026

- Incident / failure — The custom model path could not check whether a model understood an image. A successful text label alone cannot establish visual capability.
- First loss — The existing custom IPC method accepts a prompt and numeric label format. Its native session has no image input.
- Root cause — The default Gemma image service and custom text adapter have different input contracts. Reusing the text adapter for a vision model would discard the crop.
- Why previous checks missed it — Existing checks covered the default image path and custom text independently. Neither needed an alternate backend to receive the same PNG and prompt together.
- Prevention added — Use a separate image method on the serial private service with the existing lease, owner callback, cancellation and deadline. Require private digest filenames, per-model caches, one fresh conversation per request and bounded JSON or explicitly typed single-line replies. Recheck Gemma readiness after a switch. Verify underlying API names, image delivery, response rejection, engine reuse and disposal.
- Remaining prevention gap — The backend is inactive pending separate installation and capability checks. On the Mac JVM the compiled adapter ran real CPU inference on synthetic PNGs. Qwen2-VL read four of four offers exactly and SmolVLM2 read three, appending unrelated text once. Both invented an offer on the negative image. No generated line is sufficient evidence for a field. A future offer suggestion requires unique exact agreement with owned crop OCR. Phone compatibility, Android latency and model accuracy remain unverified. All save gates stay unchanged.
- Evidence — 39 focused tests passed. The Java 17 suite passed 1,615 tests with seven skips. Both debug assemblies, release R8, candidate invariants and whitespace passed. Both debug app APKs include the arm64 LiteRT-LM and existing inference JNI libraries. The pinned 0.18.1 AAR is runtime-only because of Java 21 bytecode. Its Kotlin 2.4 and coroutines 1.11 transitives broke the existing compiler, so the app keeps its own Kotlin and coroutines versions. R8 reports Kotlin metadata warnings. Verify native signatures and release behavior again before activation.

### Selecting a local coupon image reader · 15 December 2026

- Incident / failure — A compatible image model could not participate in measuring a coupon or checking a crop. The custom text picker could accept only text tasks.
- First loss — Settings stored a text reader choice. Preflight, measured layout and crop verification still selected Gemma directly.
- Root cause — The app lacked a verified image capability tied to immutable model bytes at admission and completion. A text compatibility check gives no evidence that a second image will change a model’s answer.
- Why previous checks missed it — The private image transport and default Gemma tests covered independent endpoints. They did not exercise selection, unsupported roles, model changes during inference or an unresolved printed offer.
- Prevention added — Test each requested role on changing synthetic pixels before publishing a private digest and generation. Preserve prior selection on failure, check the global switch, and drop stale replies. Keep text priority. Restrict custom layout to measured IDs in review-only routing and require review after custom field assistance. The limited reader can propose only a unique complete owned OCR discount line, with all disputes retained. Serialize digest-scoped release before removing private files. If release cannot be confirmed, keep the files.
- Remaining prevention gap — Real Android compatibility, latency, fresh screenshots and coupon accuracy remain unmeasured. An interrupted operation or uncertain native close may leave private files. Device-specific activation must still pass. Automatic saving permissions are unchanged.
- Evidence — 161 focused tests passed. The full Java 17 suite passed 1,633 tests with seven skips. Both debug assemblies and release R8 completed with the known Kotlin metadata warnings. Candidate invariants and whitespace checks passed. A separate Mac JVM run used genuine CPU inference through the compiled engine on synthetic graphics. Comparing those outputs with the compiled OCR pointer resolver accepted four of four Qwen2-VL offers and three of four SmolVLM2 offers. It rejected a merchant suffix and both invented discounts on the negative control. This checks transport and matching only.

### Shorter default Gemma crop prompts · 16 December 2026

- Incident / failure — Field checks send repeated alias metadata and coordinates to native inference even for distinct crop text.
- First loss — The default field adapter serializes the host evidence table in full after the verifier has already bound each OCR row to its alias.
- Root cause — The same representation served validation, budgeting, evidence restoration and model input. Native inference received an extra alias list plus four coordinates per row.
- Why previous checks missed it — Parser, ownership and budget tests exercised full evidence. They did not measure the final default request at the runtime boundary.
- Prevention added — For unique validated rows, the last default transport step sends each alias and its exact text once, in order. Ambiguous, repeated, malformed or legacy inputs keep their existing behavior. Runtime capture tests protect ID gaps, punctuation, Unicode, ambiguous text, controls and the full host representation. Custom vision and image-only paths retain their requests.
- Remaining prevention gap — Shorter text alone does not establish a latency or accuracy gain. Compare real device time and review outcomes on the same inputs before drawing conclusions. Automatic saving remains disabled.
- Evidence — The representative field prompt shrank from 545 to 477 characters. Java 17 checks passed for 80 focused tests and 1,636 full-suite tests with seven skips, both debug assemblies and the candidate invariants.

### Unfamiliar card blocked before visual verification · 16 December 2026

- Incident / failure — A Gallery upload produced one complete measured coupon, yet the queue offered no editable fields. The crop contained separate merchant, product, benefit, code and action rows.
- First loss — The hybrid adapter stopped at NO_CROP_IDENTITY. It recorded observed OCR without asking the configured reader, leaving no accepted raw crop for the existing review transaction.
- Root cause — A verified merchant or offer had to exist before the reader could suggest either. Also, a store suggestion appeared only as a placeholder, requiring the user to retype it.
- Why previous checks missed it — Coverage exercised one unresolved field and rejected unanchored crops. It lacked a fully owned unfamiliar card with both identity fields unresolved and independent redemption structure.
- Prevention added — Constrain the additional leased JSON request to a single current measured card under review. Require a distinct code row and redemption action. Accept only an in-order complete OCR block with separate merchant and offer roles. Preserve unknown code and expiry, accepted raw crop evidence and two rejected confirmation hints. Let users explicitly copy each suggestion into an empty editable field. A failed request or stale settlement keeps review blocked. No automatic-save permission changes.
- Remaining prevention gap — Unreadable logos, overlapping rows, missing structure and incomplete answers still block this route. Synthetic projections cannot establish live reader accuracy or latency. Independent phone testing must verify the reported case, the negative and the grid through explicit review, exact save and replay.
- Evidence — 72 targeted tests passed. A JVM heap failure in the bitmap derivative control required a separate 1,536 MB test heap. The unchanged Java 17 suite passed 1,644 tests with seven skips. Debug app and test assemblies, candidate invariants and whitespace checks passed.

### 16 December 2026 · Review an isolated code and verify a fixed offer partition

- Incident — A measured card reached review on the phone, but the code required manual editing. The prior field request took 38.832 seconds for 98 input and 34 output tokens. The upload took 47.268 seconds, excluding 66.58 seconds of setup.
- First loss — The unlabelled token check discarded the actual same-cell observations after deciding whether they agreed. The adapter used the code row to corroborate a card and dropped it when proposing the identity fields.
- Root cause — An agreement threshold for supported values also limited what the user could inspect. The default reader regenerated row identifiers even though the adapter allowed only one exact partition.
- Why previous checks missed it — Earlier tests proved the two identity pointers and successful reviewed saves. Manual correction could satisfy the save test without any usable code option.
- Prevention added — Keep real boxed OCR readings separate from field authority. Exclude the copy glyph, refuse split or unrelated text, and require one shared current span for lookalike options. Permit one original-scale word read of the isolated cell only for confusable tokens without a matching alternative. The default reader answers one strict Boolean about the store and whole offer. Any uncertainty or malformed response blocks the new hints. Other reader contracts, supported fields and automatic-save gates are unchanged.
- Remaining prevention gap — If all readers miss the same glyph or split a token, a user may still need to edit it. A shorter response contract does not establish actual latency or accuracy. Measure the reported card and two controls through explicit reviewed saves and replay on the phone.
- Evidence — 83 focused checks passed, including positioned Tesseract word boxes, rejected split readings, evidence provenance, explicit confirmation, dismissal, cancellation and strict parsing. Java 17 full suite passed 1,649 tests with seven skips. Both debug assemblies, candidate invariants and whitespace checks passed.

### 16 December 2026 · Bind short role names to original OCR rows

- Incident — The revision 2 phone run completed a field request in 25.779 seconds with 50 input and 16 output tokens. The upload took 33.920 seconds after 70.731 seconds of health setup. The reported card had no review hints. The negative and grid remained stable.
- First loss — A completed response did not produce a complete identity partition. The adapter therefore never reached the code review options.
- Root cause — Changing the default request from ordered role arrays to a Boolean made every review hint depend on receiving exactly one affirmative key. A 29-character response alone cannot distinguish a negative answer from an invalid shape.
- Why previous checks missed it — Synthetic Boolean tests established strict rejection behavior. They did not establish that the phone would return the required answer for a card it had previously identified.
- Prevention added — Restore the earlier instructions, arrays and strict complete ordered partition. Use shorter names only inside the default identity request. Resolve those names back to original OCR indices including gaps. Use full IDs before inference on collision or exhaustion. Test direct and fenced JSON, exact unique whole-line echoes, mixed and invalid answers, cancellation and access to code choices only after successful identification.
- Remaining prevention gap — Neither the model's interpretation nor device latency follows from prompt length. Independent phone verification must still measure reviewed saves, option availability, replay and timing. No retry, authority or automatic-save change.
- Evidence — The three-line synthetic request and expected answer each omit six characters compared with the original short test IDs. The custom request and ordinary path retain their original IDs. Java 17 passed 84 focused and 1,650 full-suite tests with seven skips, both debug assemblies, candidate invariants and whitespace checks.

### 16 December 2026 · Verify a returning session on its first leased crop

- Incident — Revision 3 on the phone completed five reviewed saves and replay. The reported card offered two real code options and the simulated reviewer confirmed the right one. Explicit setup took 61.413 seconds including a 30.274 second synthetic generation. The subsequent warm upload took 41.569 seconds, including 31.376 seconds of native field inference with 89 input and 34 output tokens.
- First loss — A returning cold hybrid field request enters the same synthetic generation path even when the installation signature is verified and a real image request has already been reserved. The earlier phone setup measured explicit activation separately and was not itself a returning-session measurement.
- Root cause — Ordinary preflight must prove the process before it schedules work. Applying the same requirement to an already leased, ready-to-send crop adds a redundant generation. The identity request also retained long instructions after its identifiers were shortened.
- Why previous checks missed it — Tests covered cold health checks and warm extraction separately. Explicit setup before each phone test hid the returning-session cost.
- Prevention added — Keep ordinary, fresh and recovery preflights. For the leased default field path only, serialize preparation and recheck the installed signature, owner, selection and enabled state. Preparation cannot certify a process. Keep the existing successful inference callback as proof. Shorten instructions only for a complete local alias map, keeping strict role parsing and full-name fallback.
- Remaining prevention gap — Engine initialization and real generation still cost time. Device timing and correctness need paired warm and returning-process checks. The optimization makes no claim about other layouts, new readers or automatic saving.
- Evidence — Java 17 passed 128 focused checks and 1,657 full-suite tests with seven skips. Both debug assemblies, candidate invariants and whitespace checks passed. Host checks cover concurrent preparation, ordinary proof after an endpoint change, cancellation, service death, stale admission, opt-out, reader choice, shorter prompts and role integrity.

### 16 December 2026 · Restore the verified identity prompt

- Incident — Revision 4 finished explicit warm setup on the phone. The reported Gallery card took 48.551 seconds, including 39.156 seconds for field verification. Native completion took 39.053 seconds with 60 input and 42 output tokens. The card had no review hints. The negative and grid controls matched.
- First loss — The completed object did not yield a usable identity partition before the review adapter could offer code confirmation. The payload was not retained.
- Root cause — Changing the identity instructions removed the previously successful request wording. The new request failed the review contract on this run. A native completion alone cannot distinguish a refusal from a malformed or incomplete field selection.
- Why previous checks missed it — Host tests measured a shorter input and validated synthetic answers. They could not establish the device reader's role selection, output length or elapsed time.
- Prevention added — Restore the production field harness byte for byte from revision 3, check the full instruction string with only the row aliases changed and retain the full-ID fallback check. Keep the independent returning-session optimization, owner checks, parser and save gates unchanged.
- Remaining prevention gap — The warm regression prevented the revision 4 returning-process check. Repeated model output and actual cold startup cost still need independent device proof.
- Evidence — Production blob a40251768eca96bb24d7a7d3105427174b47b151 matches revision 3. Java 17 passed 128 focused and 1,657 full-suite tests with seven skips. Both debug assemblies, candidate invariants and whitespace checks passed.

### 16 December 2026 · Preserve compact Vault code sections during the Gallery update

- Incident — Installing the Gallery build as originally prepared would have enlarged the code section on an ordinary ticket from 72 dp to about 90 dp.
- First loss — VaultTicket measured the minimum code height by dividing the capped body height by the artwork ratio.
- Root cause — The latest Gallery branch and the installed Vault layout had diverged before the code section acquired its own ratio.
- Why previous checks missed it — Separate UI and Gallery checks covered their respective branches. Neither compared the prospective update against the installed UI source.
- Prevention added — On 84be10422dd0e00ee647df5d38e0afffeffd33d9 use the renderer and renderer test from ca095a9d0350bd68c2eb4579b62d0934bd95762a. Use 72/146 of the capped body height and preserve natural text growth, tilt and artwork. Shift only the loading sample band in the extraction UI test, retaining all 57 newer lines.
- Remaining prevention gap — Host checks cannot confirm the installed package, data retention or physical rendering. Independently verify compatibility before an in-place update. Do not clear data or uninstall.
- Evidence — Java 17, 17 focused passes, 1,657 full-suite passes and seven skips. The ordinary arm64 debug and Android test APKs built and passed signature checks. All three generated automatic-save switches are off. Source parity, candidate invariants and whitespace checks passed.

### 16 December 2026 · Removing an unreadable queue upload

- Incident — Failed uploads and reviews without an editable draft offered only Retry. Dismissing a session would leave the upload records and private files behind.
- First loss — CandidateSessionCard rendered both Retry states in a generic panel. The recovery boundary offered no confirmed deletion of an authoritative session.
- Root cause — Queue visibility groups uploads by image hash, but a removable upload belongs to one session with independent revisions, leases and potentially several submitted intake links. Deleting by hash could erase another upload.
- Why previous checks missed it — Previous recovery tests exercised retry, review and dismissal. They never required destruction of the selected upload or retention of a sibling’s original admission conditions.
- Prevention added — Use the neutral Vault ticket and offer Remove after Retry. After confirmation repeat the exact visible revision, editable draft, saved links, lease and intake checks in Room. Delete that session’s eight child sets and submitted links together. Preserve historical counts on surviving batches. Recheck original and shared files before cleaning generated private paths, and let the user retry incomplete cleanup.
- Remaining prevention gap — Cleanup retry lives in the current screen’s ViewModel. A process death after database commit or abandoning the retry can leave private files. Deletion is irreversible and a scoped source revert only withdraws the action. Independent device UI verification remains separate.
- Evidence — Java 17 passed 22 focused tests, including nine real Room tests, and 1,667 full-suite tests with seven skips. Both debug APKs, candidate invariants and whitespace checks passed. The first 2 GB build failed in APK packaging. A fresh Gradle daemon with a 4 GB heap completed the checks. No device data, extraction or saving behavior changed.

### 16 December 2026 · Uploads inherit the selected appearance

- Incident — People who selected Dark could still see a light reading screen and light uploaded coupon review.
- First loss — CouponFormScreen entered UploadTaskTheme for reading or review, which supplied a second, always-light palette. MainActivity also initially supplied System despite a current stored mode.
- Root cause — Revision 12 of the Gallery specification required a light task and status bar restoration. The user's current preference request supersedes that requirement in appearance-inheritance revision 1.
- Why previous checks missed it — Isolated light screen checks bypassed the form wrapper and did not compare a selected mode with an opposite system preference.
- Prevention added — Collect the initialized theme StateFlow and keep the existing root theme responsible for colors and status icons. The route regression renders processing and review through CouponFormScreen with synthetic state and checks both overrides and both System appearances.
- Remaining prevention gap — Host checks compile the visual regression. Independent API 36 execution and actual Settings changes remain separate. Other screens and OS-owned dialogs are outside the synthetic route test.
- Evidence — Java 17 passed 1,667 full-suite tests with seven skips. Both debug assemblies, candidate invariants and whitespace checks passed. No extraction or saving changes.

### 16 December 2026 · Gallery review without model authority

- Incident — A complete single card and the active section of a mixed voucher list both sent the user to manual entry with Gemma off. Retry kept the grid unresolved.
- First loss — HybridCandidateAdapter required a model response even with an independently located code and ordered identity rows. CandidateLayoutProposalEngine required every primary box to match the active lattice. Both workers excluded later layout revisions.
- Root cause — The path conflated field acceptance with eligibility to show an OCR reading. A second OCR pass could duplicate expired labels, group a detached copy control with a code or confuse a currency mark with a digit.
- Why previous checks missed it — Homogeneous grids and successful model responses did not exercise inactive rows, clipped peers, reader discrepancies or a previously measured retry. Replaying only the stored whole lines missed differences in the live bounded word pass.
- Prevention added — Check the user switch before claiming a Gemma field request. Preserve independent, owned crop options as rejected evidence needing explicit review. Require the primary section and expired labels, fresh direct measurements, an isolated active lattice, local actions and codes, and a separate reading of each persisted crop. Keep glyph and digit checks for currency and actual same-span alternatives for ambiguous codes. Retry remeasures the same source only after an undecided measurement snapshot. No schema or automatic-save changes.
- Remaining prevention gap — OCR and icon spacing vary. Weak cells or inconsistent histories can still require manual entry. The two reported examples are development evidence. Independent exact-commit acceptance and wider unseen layouts remain separate.
- Evidence — Java 17 passed 151 focused tests and 1,676 full-suite tests with seven skips, both debug assemblies, candidate invariants and whitespace checks. A private replay exercised the original mixed image with recorded lines. On isolated precommit builds the orchestrator reported one single-card and four active grid saves after explicit taps via Retry, with database readback. The two builds were checked separately. No customer content or temporary diagnostics ship in this change.

### 2026-12-16 · Vault ticket typography and visible codes (revision 8)

- Incident — Similar offers appeared at different sizes. Codes required a tap, disappeared after four seconds and occupied extra space below longer offers.
- First loss — VaultCouponCard selected type by string length. CouponCard controlled a shared reveal timer. VaultTicket based code height on offer height.
- Root cause — Three display decisions relied on character counts, elapsed time and unrelated artwork dimensions instead of the actual text layout.
- Why previous checks missed it — Existing tests specifically required the old masking and proportions. They did not compare short and long offers across both renderers.
- Prevention added — Both renderers wrap the full offer at 26/32 sp and show the mapped code or absence or trust label directly. Vault centers the code in an independent 52 dp minimum band. A subtle exterior shadow and themed edge preserve open perforations. Compose tests cover sizing, wrapping, visibility beyond four seconds, taps, tilted stubs, edges and loading motion.
- Remaining prevention gap — Visible codes can be seen by nearby people, a tradeoff of the requested at-a-glance display. No storage, trust, logging, copying or extraction changes. Independent emulator checks remain separate.
- Evidence — Java 17 passed six focused mapper tests and 1,676 full-suite tests with seven skipped. Both debug assemblies, candidate invariants and whitespace checks passed. All three automatic-save flags remained off.

### 2026-12-16 · Verify complete text in narrow Vault tickets

- Incident — The 268 dp Compose test reported overflow on the short offer in both renderers.
- First loss — The assertion interpreted the paragraph width returned by GetTextLayoutResult as the visible extent of the text.
- Root cause — On the disposable emulator the short line ended at 136.75 px within a 138 px node. Semantics reported 610 or 620 px of available paragraph width. The extra blank width set the overflow flag.
- Why previous checks missed it — Host builds compiled this Android test but could not exercise its text layout. The original failure gave no axis or line dimensions.
- Prevention added — Check the actual node, full input text, both axes of every line, contiguous character coverage, final character, no ellipsis and no vertical overflow. Keep the original wrapping and typography checks. No production behavior changed.
- Remaining prevention gap — Other font engines and scripts need their own rendering evidence. Visible-code privacy remains unchanged.
- Evidence — The targeted emulator rerun and all 12 ticket and extraction Compose tests passed. Java 17 confirmed the unchanged unit suite and both assemblies up to date or built successfully. Candidate invariants and whitespace passed.

### 2026-12-16 · Gallery crop labels after local review evidence

- Incident — A measured upload waited 47.023 seconds for model field labels plus 3.337 seconds of preparation for the only permitted identity partition. Code alternatives still needed user review.
- First loss — HybridCandidateAdapter.project selected a vision reader and requested identity before checking the independent code token. Ordinary suggestions could also be requested when every usable line would fail the adapter's postfilter.
- Root cause — The local identity partition was a fallback after model selection. Reader capability therefore controlled access to independent OCR evidence.
- Why previous checks missed it — Prior cases verified resulting readings and rejection of bad replies without measuring provider calls across every reader or testing an unresolved field with no free evidence.
- Prevention added — Require trusted field admission before any single-card identity options. Check the existing ordered block and bounded token once. All five reader modes preserve the same local readings for explicit review. Without that token, only field-capable vision can suggest identity through the existing strict selection. Ordinary labeling needs an unused, nonblank, contained OCR line and still rejects reserved picks.
- Remaining prevention gap — Good for the measured review path. Incorrect OCR remains possible and options still require user action. No model permission, ownership, field acceptance or save authority changed. Actual latency and wider layout coverage need separate evidence.
- Evidence — HybridCandidateAdapterTest reproduced one redundant request in each of two cases before the change. Afterwards both were zero. Useful requests still reached the provider and malformed, reordered, missing and foreign answers failed closed. Java 17 passed 33 focused tests and 1,679 full-suite tests with seven skipped, both debug assemblies, candidate invariants and whitespace checks. No device or corpus run.

### 2026-12-16 · Global Compose spacing

- Incident — Unequal gaps made related labels and values look disconnected. A nested Vault list could apply an additional gutter and stack its child padding on the list spacing.
- First loss — BrandSpacing combined 2 dp label gaps and line widths with the spacing scale. Composables also used literal padding, including 18 dp ticket insets and 6 dp gaps.
- Root cause — Renderers chose distances independently without defining whether the container or child owned a gap.
- Why previous checks missed it — Card tests exercised visibility, dimensions and actions but did not enforce a spacing scale across Compose.
- Prevention added — BrandSpacing defines a four-dp scale with 4 dp label, 8 dp inline, 12 dp sibling, 16 dp inset, 20 dp gutter, 24 dp section and 32 dp major-group defaults. The Vault list owns its gaps. Loading and populated tickets share an inset. BrandStroke preserves thin widths. Run python3 scripts/check_compose_spacing.py to catch off-grid tokens and direct literal spacing, including multiline and conditional arguments.
- Remaining prevention gap — A source check cannot infer grouping or catch every indirectly computed gap. Inspect nested surfaces, narrow layouts, large type and both themes on-device. No changes to extraction, persistence or automatic saving.
- Evidence — Seven synthetic spacing probes, spacing and candidate invariant checks and whitespace checks passed. After a heap failure in OriginalCorpusMetamorphicTest, a Java 17 rerun with a temporary 2 GB test heap and one fork passed 1,679 tests with seven skipped and built both debug assemblies. Device acceptance remains separate.

## 2026-12-16 · Compose design ownership, revision 2

- Incident. CouponTracker screens could look inconsistent despite shared spacing.
- First loss. Rendering code chose private dimensions, opacity and control variants after reading the Brand theme.
- Root cause. Shared components lacked a surface navigation variant and a wrapping control group. Screen authors independently supplied presentation defaults.
- Why missed. The original guard recognized fixed padding and gaps only. It ignored size, type, color, opacity and control ownership.
- Prevention added. Brand dimensions and artwork roles now own geometry, with shared gutters, wrapping controls, button and chip reuse. The source guard checks literal styles, repeated controls and unused new roles. The Compose audit pins the content gutter, target, ticket stub and offer typography.
- Evidence. Java 17 debug unit tests recorded 1686 tests, 7 skipped, zero failed. Both debug APK builds, the guard over 61 Compose files, candidate invariants and whitespace checks passed locally.
- Remaining prevention gap. The scanner is lexical. It cannot prove visual consistency or understand every Kotlin expression. Independent rendered checks of narrow layouts, large text and both themes are still needed. Legacy XML and platform views are outside this revision. No extraction or save behavior changed.

## 2026-12-17 · Review fidelity and sibling replay

- Incident. The 23 development images included missing code options, a shortened store, midnight replacing a printed time and a no-code pair sharing one saved ID.
- First loss. Expiry resolution kept only a calendar day. Field review discarded labelled tokens and ignored merchant footers. Reviewed readback expected an empty date even after a sibling already supplied one.
- Root cause. OCR evidence can be line-based or token-based. The old checks assumed one format and treated the incoming review as the entire final record.
- Why missed. Date-only and single-candidate checks could pass while losing clock precision or rejecting a richer existing record.
- Prevention added. Bind a labelled clock to the parsed local day. Gate compact day headers on trusted review grids and reliable capture. Require explicit selection for an action-separated time, a longer merchant caption or disputed OCR alternatives. Reuse a richer exact reviewed sibling in the same revision and reject conflicting dates transactionally.
- Evidence. 109 focused tests passed. Java 17 full host suite ran 1,709 tests with seven skipped and no failures. Both debug assemblies, candidate invariants, Compose spacing and whitespace checks passed locally.
- Remaining prevention gap. Local coverage only. Verify real OCR segmentation, the time choice, review ordering and saved IDs on the original phone screenshots. Ambiguous glyphs still require review. Reject partial surfaces and leave automatic saves gated.

## 2026-12-17 · Android design system and focus contours

- Incident. The design review found rectangular focus on rounded tabs and tickets and inconsistent control states between Compose, the older XML layouts and the widget.
- First loss. At the rendering boundary, each screen chose a Material control or input modifier separately. The rectangular hit target did not describe the visible pill or either piece of the ticket.
- Root cause. Visual roles, interaction sources and drawing geometry had separate owners. The old guard checked a subset of direct calls and skipped XML, the widget and non-Compose views.
- Why missed. Earlier checks covered spacing, resting colors and tap results. They did not focus the production controls or examine the pixels around notches and the rotated stub.
- Prevention added. Brand controls and semantic roles now share type, state ink, depth and shape. The Vault observes the same source that handles input. Ordinary controls use a 2 dp ring with 3 dp clearance. Tickets use their own clipped edge at zero offset, including the notch lip and separate Used stub, and preserve the 146 dp body, 52 dp code band and transparent holes. The style guard checks direct controls and XML aliases against both palettes. Native calendar, checkbox, radio and crop slider calls have narrow Material exceptions for focus, selection and drag semantics.
- Evidence. MCP status available. The linked graph omitted Android Kotlin symbols, so targeted source confirmed the owners. Eight focused JVM tests passed. Java 17 with a temporary 2 GB test heap and one fork recorded 1,712 tests, seven skipped and zero failures or errors. Debug and Android test APKs built. The style guard covering 103 Kotlin files and visual XML, candidate invariants and whitespace checks passed.
- Remaining prevention gap. The guard is lexical and cannot prove rendered geometry. BrandInteractionComposeTest and VaultTicketComposeTest compile. Independent light and dark device checks of focus, presses, selection, open cuts and narrow or large type layouts remain pending. Crop math, review choices, extraction and storage retain their existing owners. Revert this commit to roll back the presentation change.

## 2026-12-17 · Focus inside clipped control hosts

- Incident. Host review of the initial design-system change identified hidden focus around rows in Settings, queue recovery buttons and camera or preview actions. The Save test also expected background at a point inside its focus ring.
- First loss. The ring extended past the clipping boundary of a panel or ticket. On camera controls, a clip or padding modifier preceded the ring and changed its available area.
- Root cause. The external 3 dp gap assumed clear space around every face. The corner probe ignored the radius and width of the expanded curve.
- Why missed. The previous isolated fixture supplied generous padding. Host compilation did not exercise the raster assertions.
- Prevention added. Clipped hosts now draw the 2 dp ring with contrasting ink and a 3 dp internal gap. The sheet close action has top clearance. The shutter retains its 72 dp face and recovery stays in the 52 dp band. Regressions cover all four inset edges on a production settings row and retry and remove actions, explicit exterior and arc samples, and one Enter activation. The geometry fixture uses standard font scale. Large type remains covered separately.
- Evidence. MCP status available. The graph lacked the Compose test symbol, so source and geometric checks supplied the proof. A host calculation checked three radii at eight densities. Java 17 recorded 1,712 unit tests with seven skipped, zero failed or errored. Debug and Android test assemblies, the Android style guard, candidate invariants and whitespace checks passed.
- Remaining prevention gap. No device or emulator ran. Independent rendered checks remain pending, including controls over live camera content. The follow-up changes presentations and their tests only. Revert the follow-up commit to roll them back.

## 2026-12-17 · Camera guides and shared animation roles

- Incident. Camera hints, image loading and extraction animations still carried screen-specific timing or defaults after the first visual ownership pass.
- First loss. The overlay converted a literal touch target to pixels. Hint renderers chose delays, draw order, offset and animation specs at their call sites.
- Root cause. The design system exposed spacing and colors but did not own all animation policies or a shared XML touch role.
- Why missed. The guard matched literal dp values and some control calls. It missed TypedValue conversion, z-order, nonliteral animation builders, implicit transitions and repeated image crossfade flags.
- Prevention added. Shared motion specs retain the existing hint, skeleton, expansion, image and zoom treatments. A 48 dp XML touch target matches Compose. The guide keeps its 2 dp foreground and 4 dp backing. Dashboard ink uses the same strict threshold, without changing extraction quality scoring. The guard checks these patterns, with limited exceptions for scanner navigation and ViewModel status clearing.
- Evidence. MCP status available. The linked graph lacked the Android Kotlin symbols, so source and local Compose 1.6.2 bytecode established the defaults. Four focused JVM tests passed. A concurrent APK build coincided with duplicate generated classes during the initial host run. The Java 17 retry used separate build and project cache directories, a 2 GB test heap and one fork. The full suite recorded 1,714 tests with seven skipped and zero failures or errors. Debug and Android test APKs, the Android style guard, candidate invariants and whitespace checks passed.
- Remaining prevention gap. A lexical guard cannot certify live rendering. Phone fixtures use the device density and text scale, with twelve independent synthetic screenshots plus guide checks against bright and dark imagery. The extracting ticket stays passive while the queue tab has focus. Instrumentation compiled locally. Device and installation evidence belongs to the separate acceptance run. Revert the scoped commit to roll back.

## 2026-12-17 · Open Vault ticket notches

- Incident. Prior phone captures showed a narrow vertical line across both side cuts, even where the parent was visible inside the card.
- First loss. The outer shadow in `ticketPiece` excluded the uncut exterior but continued through the part of each circular opening beyond the card edge.
- Root cause. The paper and shadow passes used different clipping geometry.
- Why missed. Earlier edge assertions checked the inside of each cut and the shadow elsewhere. Neither sampled the mouth spanning the edge.
- Prevention added. The shadow now excludes each piece’s original notch path before the shadow offset. The padded, split-color test samples 480 points across both mouths, above and below the seam, for active, expired, loading and tilted used tickets in both themes. The existing controls still check perforations and opaque bridges.
- Evidence. MCP status available. The graph lacked `ticketPiece`, so the local source and phone evidence established the cause. Java 17 recorded 1,714 tests with seven skipped and zero failures or errors. Both debug APK assemblies, the Android style guard, candidate invariants and whitespace checks passed.
- Remaining prevention gap. The expanded pixel assertions compiled on the host. Independent device verification is pending. Revert the scoped change to roll back.

## 2026-12-17 · Image-first Coupon Details

- Incident. The saved image came after the offer, code, expiry and reminder. The reminder scrolled away with the rest of the details.
- First loss. CouponDetailContent emitted the viewer last among the main fields and owned the reminder sheet inside a body row.
- Root cause. The reading order followed individual cards. Usage history shared the reminder control, making it easy to lose when moving the action.
- Why missed. The old visual audit checked the isolated offer component. It could not distinguish order on the full screen, persistent header actions or which source was open.
- Prevention added. The matched source preview now comes first. The original stays view-only and only the saved image has a share action. With no image the store leads. The offer, compact metadata and usage precede the code. Copy sends the exact nonblank code only when the previous trust and cleanup checks permit it. A missing value has its own label alongside the distinct not-visible and no-code-needed states. The alarm owns the same reminder sheet and eligibility, with a scheduled description. Mark used stays separate. Used takes precedence over Expired.
- Evidence. MCP status available. The linked graph lacked the Kotlin symbols, so direct inspection confirmed the screen, ViewModel and shared viewer. Java 17 recorded 1,707 passed and seven skipped with no failures or errors. Debug and Android test assemblies, style guard, candidate invariants and whitespace checks passed. Four synthetic Compose tests compiled for selection guards, preview order and sharing, copy and reminder callbacks, and both themes including 320 dp with enlarged type.
- Remaining prevention gap. The callback fixture avoids real clipboard writes and the share chooser. Device rendering is pending independent acceptance. Revert the scoped commit to roll back without changing stored data.

## 2026-12-17 · One Vault ticket in Coupon Details

- Incident. Coupon Details put the original screenshot, offer and code in independent sections. A saved coupon could be only a small part of that screenshot.
- First loss. The scrolling column picked the source preview before the saved image and rendered the code in a separate card.
- Root cause. Reordering the sections did not give them the shared Vault ticket structure or distinguish the selected coupon from its wider source.
- Why missed. The existing tests asserted order, viewer ownership and actions, without checking visible image corners or the shape between sections.
- Prevention added. Details now calls the same VaultTicket as the list. It fits the selected record’s complete saved image, presents the offer and code together below the seam and keeps used details attached. With no saved image the offer fills the upper slot and the code fills the lower one. The matched original remains separately viewable without a Share action. Copy eligibility, alarm, usage, navigation and storage remain unchanged.
- Evidence. MCP status available. Missing Kotlin symbols required direct inspection of the renderer, fitted image and existing viewer. The updated Compose suite checks perforations, paper bridges, open notches, four markers on a tall saved image, keyboard focus clearance, long codes, both themes and the manual fallback. Java 17 recorded 1,707 tests passed, seven skipped and no failures or errors. Both debug assemblies, style and candidate guards and whitespace checks passed.
- Remaining prevention gap. Phone rendering is pending separate acceptance. Synthetic tests do not exercise a real share destination or clipboard. Revert the scoped UI commit to roll back.

## 2026-12-17 · Shared preview, ghost controls and Vault headings

- Incident. Details led with the saved crop, the code repeated its label, Active had an extra inset, and icon-only buttons mixed filled and transparent surfaces.
- First loss. Details bypassed the review preview when picking the image. SectionHeader applied a second horizontal gutter. The two Compose icon wrappers and local camera or image modifiers selected different backgrounds.
- Root cause. The previous component pass centralized spacing and focus without enforcing one transparent icon owner. The previous details layout explicitly preferred a saved crop. This revision supersedes that display preference.
- Why missed. Earlier tests checked an isolated heading and focused glyphs, without comparing neighboring section origins or resting and disabled backgrounds. Every production list position already used the same offer style.
- Prevention added. Details and saving share the fitted review preview. Matched originals are view only. A saved fallback and the separate saved crop viewer keep sharing confined to the coupon image. Open and Fit sit below the image. The bottom strip uses white content on black with an accessible code description. Copy keeps the same trust checks. Ghost actions share a transparent owner, focus and pressure feedback. Two-tone camera glyphs preserve contrast without painting a button background. Active, History, queue and search share a heading and use one page gutter. The guard checks icon ownership, overrides, icon-only text buttons and XML styles.
- Evidence. MCP status available. Kotlin symbols were missing, so targeted source established the rendering paths. Java 17 recorded 1,708 tests passed and seven skipped with no failures or errors, including five token checks. Both APK assemblies, style guard self-tests, candidate invariants and whitespace checks passed. New Compose coverage exercises original and fallback viewers, code strip contrast, transparent controls and aligned headings.
- Remaining prevention gap. Device screenshots, live camera contrast and legacy fragment rendering require independent verification. The source guard cannot resolve every indirect modifier. Revert the scoped change to roll back. No coupon data or extraction policy changed.

### 2026-12-17 · Review preview and resting icon test correction

- Incident. Physical QA on 52f02cd66 passed eight of twelve checks, including the two real coupon cases. Four assertions in the synthetic fixtures failed.
- First loss. Two selectors looked for “Fit width” while the preview exposed “Fit to width”. Two pixel probes tested the inside of a focused Material icon as if it were resting.
- Root cause. The fixtures duplicated localized text and conflated transparent containers with transient focus feedback.
- Why missed. Host assembly verified compilation. Only the phone run exercised the shared accessibility labels and composed focus layers. Independent resting captures showed black beneath Copy in both themes.
- Prevention added. Use the preview action resources and bring controls onscreen before tapping. Check transparency before requesting focus. Keep separate checks for focus rings, pressed states, the white glyph and both black strip edges.
- Evidence. MCP was available but did not index these Kotlin symbols. Confirmed against source and the twelve-test device log. Java 17 rebuilt the instrumentation APK. Unit and debug assembly tasks were up to date. Both static guards and whitespace checks passed.
- Remaining prevention gap. Repeat the corrected fixtures on the device. This change only affects instrumentation and its evidence.

## 2026-12-17 · Vault ticket alignment and dark surfaces

- Incident. Short offers started lower than wrapped offers. Queue mixed tickets with rectangular panels. Dark tickets were hard to distinguish from the Vault canvas.
- First loss. The shared body centered content in its minimum height. CandidateSessionCard sent review, area checks and loading through a separate Surface. Both ticket faces used the generic surface palette.
- Root cause. The shared ticket lacked a Vault presentation option covering alignment and state-specific surface roles.
- Why missed. Prior tests measured font size, wrapping and clip geometry independently. They omitted comparisons of header origins and Queue silhouettes across states.
- Prevention added. Vault tickets use the same top inset for short and long content. All Queue states share the existing perforated renderer and policy-controlled actions. The skeleton composites its masks over its actual paper. Dark active and Queue use #363636, History uses #303030 with #A0A0A0 supporting text and the canvas remains #141414. Light colors, the neutral Details and reading screens and the black code band are unchanged.
- Evidence. MCP status available. The Kotlin graph returned no matching symbols, so source established the paths. Six token tests passed including contrast and fill checks. Java 17 recorded 1,709 tests passed, seven skipped and zero failures or errors. Both debug assemblies, Android style guard, candidate invariants and whitespace checks passed. Added phone fixtures for offer offsets, lifecycle colors and pending, ready, area, failed and recovery ticket geometry.
- Remaining prevention gap. Device comparisons across the three tabs and both themes are pending. This presentation change leaves persistence, extraction and action policy untouched. Revert the scoped commit to roll back.

## 2026-12-17 · Layout reply format and focused crop review

- Incident. One layout reply was malformed, six offers needed edits, and two codes had a lookalike without the correct option in the Moto run.
- First loss. The request showed unquoted placeholders. Focused offers depended on merchant recognition or incomplete row references. A page reading could miss the entire alternative code.
- Root cause. The model template violated the response syntax, though the exact malformed output was unavailable. Text order mixed logos into offers. Sparse OCR and whole-page segmentation struggled on isolated numbers and codes.
- Why previous checks missed it. Tests locked the previous prompt, assumed contiguous lines and exercised a pre-read alternative.
- Prevention added. Use a valid neutral JSON template and strict parser. Check contiguous rows in one column, preserve matched digits and independently verify currency. Reread the isolated code as a word and expose only observed lookalikes. Preserve the raw clipped offer and space its terminal dots in the review hint.
- Evidence. 123 focused tests passed. Java 17 ran 1,717 tests with 1,710 passes and seven skips. Both debug assemblies, candidate invariants, spacing and whitespace checks passed.
- Remaining prevention gap. Model output can still be malformed. OCR engines can agree incorrectly or fail to see the currency. Verify the nine affected images and four controls on the Moto. Review actions stay explicit.

## 2026-12-17 · Positioned currency and isolated code choices

- Incident. Review lost a proven currency sign, withheld price readings and missed an ambiguous character despite whole-word agreement.
- First loss. Projection discarded the parser's sign proof. Tight token edges clipped digits. Column segmentation combined touching digits and word segmentation concealed a code ambiguity.
- Root cause. Review repeated OCR even when a price already had positional evidence, and required separate ink runs for every digit. A labelled code had no independent character reading.
- Why previous checks missed it. Fixtures used separated digits and assumed at least one whole-word reading included the correct choice.
- Prevention added. Carry a single aligned currency proof, check the entire digit band independently and restrict margins to owned space. Require ordered disconnected components, matching separators and two matching unrestricted single-character readings before offering one alternative. Keep both choices under explicit review.
- Evidence. Host geometry reproduced 18 distinct components and one isolated ambiguous glyph in the affected token. All 127 focused tests passed. Java 17 ran 1,720 tests with 1,713 passes and seven skips. Debug and instrumentation assemblies, candidate invariants, spacing and diff checks passed.
- Remaining prevention gap. Host OCR cannot establish on-device recovery. Merged glyphs or differing engine outputs may still require typing. Verify affected images and controls on the Moto. Automatic saving remains unchanged.

## 2026-12-17 · Measured card edge context

- Incident. A previously complete coupon was classified as occluded on repeat, leaving the layout unresolved.
- First loss. The model received a tight crop without surrounding edge contrast and a prefilled occlusion answer.
- Root cause. The enlarged view hid the visible transition from card to background. The request template supplied a decision before inspection. Which signal affected this inference remains unknown.
- Why previous checks missed it. The renderer test checked central pixels and the prompt test preserved the prior template. Neither required visible exterior evidence.
- Prevention added. Show only available surrounding source pixels for a single proposal. Position the guide and label outside the enlarged card, preserve clipping and require an explicit completeness choice. A copied template is rejected. Multi-card rendering, selection, the parser and save policy stay unchanged.
- Evidence. All 61 focused tests passed. Java 17 ran 1,721 tests with 1,714 passes and seven skips. Both debug assemblies, candidate invariants, spacing and diff checks passed.
- Remaining prevention gap. A model may still misunderstand the visible edges or return malformed JSON. Check the affected layout and controls on the Moto before claiming recovery.

## 2026-12-17 · Price window and disputed prefix recovery

- Incident. Four offers still needed price edits in the targeted run.
- First loss. On two crops, the first visible ink was a sliver from the preceding word. Touching digits failed confirmation on a third. The fourth passed a direct reread but one OCR prefix blocked projection.
- Root cause. Word boxes can end before their final stroke. Column counts conflate touching digits, and a single unsupported secondary prefix was treated as corroborated currency.
- Why previous checks missed it. Text fixtures passed resolved prices and isolated synthetic signs. They lacked neighbouring overhang and a secondary foreign prefix with matching digits.
- Prevention added. In the focused offer path, trim only ink connected to the previous word within the added margin, before blank columns. Require a positive sign match and exact whole numbers at two scales and segmentation modes. Permit a secondary foreign prefix only with a bare primary number, matched digits, no positive competing proof and isolated review.
- Evidence. The private Android probe separated projection and OCR failures. All 131 focused tests passed. Java 17 ran 1,724 tests with 1,717 passes and seven skips. Both debug assemblies, candidate invariants, spacing and diff checks passed.
- Remaining prevention gap. Two configurations of one engine can agree incorrectly. Keep the suggestion editable, require a user decision and probe the four affected crops before the targeted Gallery test.

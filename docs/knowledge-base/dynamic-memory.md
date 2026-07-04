# Dynamic Memory

This file captures dated project lessons, recent fixes, device observations,
and branch-specific decisions. For stable rules, use [Static Memory](static-memory.md).

Use [Knowledge Base Contract](knowledge-base-contract.md) to decide what belongs
here. Dynamic memory should capture dated fixes, commit summaries, device/logcat
observations, failed approaches, regression tests added, installed APK evidence,
known current bugs, and open follow-ups.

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

# Phone Corpus Production-Pipeline Rerun

Revision: 2

Title: Frozen 65-image Moto G82 production-pipeline rerun
Owner: CouponTracker orchestrator; Developer owns the run harness and evidence collection; Tester owns independent acceptance
Date: 2026-08-25
Product Intake provenance: User request on 2026-08-25 to test all 65 connected-phone images again and record every issue; accepted Planner packet supplied by the orchestrator to the Developer
User problem: The previous 65-image run found request-local Gemma failure propagation and extraction defects, but the corrected implementation has not been rerun across the same frozen physical-device corpus, so current end-to-end behavior is unproven.
User-visible outcome: A complete, correlated outcome for every one of the 65 unchanged coupon images, with the first failing pipeline stage and all observed issues recorded without risking the user's existing coupons, model, preferences, or media.
Primary user/workflow: A CouponTracker user shares coupon screenshots into the installed app and expects extraction to reach a truthful saved-or-review outcome without hanging, cross-card contamination, invented expiry, or silent loss.
Severity or business value: HIGH because extraction trust, physical-device data isolation, long-running model work, and user app-state restoration are in scope.
User story: As a CouponTracker user, I want the same diverse coupon corpus processed by the real installed pipeline so that failures are measured together and corrected from repeated root causes rather than screenshot-specific patches.

## In scope

- Freeze the 65 host images by filename, size, MIME type, and SHA-256.
- Freeze the connected device, installed APK, model, preferences, configured/effective mode, pipeline version, and app-state identity.
- Preserve and restore the user's current app databases, WorkManager database, processing artifacts, and related state while leaving Gemma, tessdata, preferences, and `/storage/emulated/0/Coupons` untouched.
- Run each image sequentially through the exported production `ACTION_SEND`/`MainActivity` path using the app FileProvider.
- Correlate exactly one durable processing session per dispatched SHA and capture session, candidate, OCR, boundary, field, stage, lease, Coupon, logcat, and UI evidence.
- Enforce a 900-second per-image timeout, an early D001-D009 Gemma-health gate, and explicit stop conditions.
- Record all terminal outcomes and cluster issues by the earliest proven failing stage.
- Restore pre-run state exactly and verify protected state with pre/post manifests and hashes.

## Non-goals

- No production Kotlin, Android test, fixture, oracle, expected-result, prompt, model, pipeline-version, or extraction-policy changes.
- No merchant-, filename-, corpus-value-, screenshot-, coordinate-, date-, code-, or offer-specific production logic.
- No automatic-save gate changes and no manual approval of review candidates.
- No model replacement. The orchestrator-authorized revision may rebuild the
  current implementation and update the same signed debug package with
  `adb install -r` after freezing a complete rollback identity.
- No tuning or correction while the corpus is executing.
- No publication, pull request, merge, release, or branch cleanup.

Impacted surfaces: Temporary host-side harness and evidence artifacts; reversible device app-state isolation; installed production intake and extraction runtime are observed but not modified.
UX states: Background intake, extracting, needs review, failed, and completed states are captured. No user review/save interaction is performed in this rerun.
Data or architecture impact: Existing private app state is moved to an app-private backup directory before testing and restored afterward. Gemma files, tessdata, shared preferences, and external coupon media are protected and never moved or cleared. The fresh test state may write only temporary sessions, candidates, evidence, crops, WorkManager rows, and any writes allowed by the already-installed effective mode.
Evidence/analytics needed: Device/package/APK/model/mode identities; source manifest; pre/post private and external manifests; per-case dispatch, correlation, terminal state, stage events, leases, OCR and candidate evidence, Coupon deltas, logcat and screenshot; aggregate health, latency, save-safety, and first-loss clusters.

## Acceptance criteria

1. Exactly one authorized physical device is used and its serial/model/API are recorded.
2. All 65 source files match the frozen SHA manifest before dispatch and their device copies match the same hashes.
3. The old installed APK/data/model/preferences/DB/WorkManager identities are
   frozen for rollback. The current worktree is rebuilt with Java 17; the
   selected arm64 APK and installed APK hashes must match after `install -r`,
   and data/model/preferences must match the pre-install hashes before launch.
4. A recovery script is generated and containment-tested before any device mutation.
5. The app is force-stopped; only exact database, `no_backup` WorkManager, and processing-artifact targets are moved aside. Gemma, tessdata, shared preferences, and `/storage/emulated/0/Coupons` remain untouched.
6. Each image is sent once, sequentially, through production `ACTION_SEND`; each dispatch receives one SHA-correlated durable session and one typed terminal result within 900 seconds.
7. D001-D009 prove that a request-local failure cannot poison later Gemma admission. The run stops early if later requests are denied solely by an earlier request, if source identity is lost, if Coupon writes violate the installed review-only mode, or if protected state changes.
8. Every case records enough durable and runtime evidence to identify the first failing stage without inferring success from WorkManager `SUCCESS` alone.
9. Review-only mode creates zero Coupon rows; full-image sentinels, partial/ambiguous/mixed candidates, model-produced exact values, and cross-card fields never authorize a write.
10. Expiry follows only the existing two rules: use an OCR-supported absolute date, or calculate OCR-supported relative days from a reliable screenshot metadata date; otherwise it remains absent/unknown.
11. Original app state is restored after success, failure, interruption, or timeout. Protected pre/post manifests, model/preferences hashes, database identities, and external corpus hashes match.
12. The final report distinguishes verified failures from unexecuted or insufficient evidence and does not treat exploratory cases as oracle-backed accuracy proof.

## Acceptance tests

- Harness containment self-test before mutation.
- ADB device/package/debuggable/run-as checks.
- Host/device SHA equality for all 65 inputs.
- D001-D009 health-gate evaluation.
- Per-case timeout, terminal-state, session-correlation, Coupon-delta, and evidence-completeness checks.
- Aggregate issue clustering and review-only zero-write checks.
- Recovery invocation and pre/post state-manifest comparison.
- Independent Tester review of the evidence root and tested identity.

Risk class: HIGH
Risk rationale: The run exercises extraction trust on a physical device and temporarily moves private app state. Incorrect containment could hide or damage user data, and misleading evidence could open unsafe save behavior.
Release target: A diagnostic evidence/report decision only. No production release or gate opening is authorized.
Rollout or release plan: Preserve the old installed artifact and app-state
identity, rebuild the current implementation with Java 17, update only the
same signed package with `install -r`, prove the artifact and preserved-state
identity before launch, then run one frozen diagnostic corpus. Feed only
confirmed repeated root causes into a separately planned implementation task.
Rollback or containment: The old installed APK is retained for `adb install -r`
rollback. A generated idempotent recovery script restores exact app-private
targets from a private backup directory and removes only fresh evaluation
targets. A trap invokes recovery on interruption. The original state remains
stopped until verification completes.
Persisted spec path and revision: `docs/superpowers/specs/2026-08-25-phone-corpus-production-rerun.md`, revision 2
Repository and remote: `/Users/C/Documents/coupontracker-qwen`; local checkout only; remote deliberately not queried
Starting branch and exact base SHA: `feature/qwen-multi-coupon-extraction` at `616b9407be99d71829240a190031d459d08a1fd9`
Working branch and target base branch: Reuse current local branch for the documentation/evidence work; no target base because publication is not requested
Publication requested: NO
Publication authorization state/source/exact scope: NOT GRANTED
PR title/body/draft state/labels/linked issue: Not applicable
Required CI checks and policy source: Not applicable to evidence execution; any later production change must follow `docs/agents/testing-acceptance-contract.md`
Required reviewers/code owners and review policy: Canonical Tester independently verifies the run evidence
Merge method and eligibility: Not applicable
Merge authorization state/source/exact scope: NOT GRANTED
Post-merge verification owner/plan: Not applicable
Branch cleanup: PRESERVE unless separately authorized
Open questions: None material before containment self-test and live device identity checks.
Bounded assumptions for non-material gaps: The 65 SHA-frozen host files under `/private/tmp/coupon-65-run-60kQxa58/source` are the intended unchanged corpus; the already-installed debuggable build and existing Gemma are the artifact under test; review-only mode is expected and is re-proven before dispatch.
Materially missing intake that blocks work: None at Developer intake. Any device disconnect, non-debuggable package, missing model, mode mismatch, source-hash mismatch, failed containment test, or inability to prove restoration blocks execution.

## Engineering ownership and shortcut audit

Product owner: User/requesting orchestrator
Engineering owner: Canonical Developer
Reviewer/QA owner: Canonical Tester
Owned layer: Host-side diagnostic harness, persisted product spec, and generated evidence only
Files likely in scope: This spec and `/private/tmp/coupon-65-run-60kQxa58/**`
Files explicitly out of scope: `app/src/**`, production resources/assets, Gradle configuration, tracked test fixtures/oracles, pipeline version, and save flags
Cross-functional handoff needed: Tester receives the immutable evidence manifest, commands, risks, restoration proof, and issue clusters.

Shortcut audit: No brand/filename/value branch; no magic crop; no regex/phrase pile; no threshold/timeout tuning as a fix; no prompt authority change; no debug business state; no hidden fallback; no synthetic Coupon; no parallel production intake/save path; no model-run-equals-verification claim; no automatic-save opening. The harness uses production `ACTION_SEND` only and changes no extraction behavior.

## MCP status

MCP status: unavailable. No codebase-memory-mcp graph tool was exposed to this Developer session. Targeted existing corpus scripts, canonical contracts, prior sealed report, and live device/package evidence are used instead. The task changes no code path, so missing graph access does not block execution-path discovery required for this test-only harness.

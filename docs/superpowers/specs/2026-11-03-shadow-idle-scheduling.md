# SHADOW idle candidate scheduling repair

Date: 2026-11-03. Owner: candidate scheduling boundary. Risk class: HIGH because a failed enqueue leaves a durable candidate session without its planned processing work. This spec persists the accepted Planner Finding A only; it does not authorize a phone run, publication, merge, cleanup, or an automatic-save gate change.

## Product Intake

Product Intake provenance: The owner's request to continue CouponTracker verification, the accepted emulator-only E02 diagnostic, its exact APK/source identity, and Planner's WorkManager scheduler remediation packet. E02's candidate SHADOW test failed during `WorkManagerCandidateProcessingScheduler.enqueue` with `IllegalArgumentException: Cannot set backoff criteria on an idle mode job`; the test never reached its Coupon-write assertion. Its [sealed result](/private/tmp/ct-laptop-emu-e02-20261103-r01/result.json) has SHA-256 `964abb3c38ec4fbee1f781b548a7c69ab830790627ea63904d2853830d0ce837`.

User problem: SHADOW candidate enqueue explicitly combines device-idle constraints with backoff, so WorkManager rejects the request before durable candidate processing. Candidate SHADOW evidence and the zero-Coupon-write assertion cannot complete.

User-visible outcome: SHADOW candidates can be enqueued while retaining the idle and battery-not-low constraints. Authoritative non-idle work keeps its existing linear 30-second backoff. No candidate automatically saves a Coupon because of this fix.

Primary user/workflow: User-initiated Coupon intake routed through the durable candidate coordinator, including SHADOW diagnostics and authoritative review modes. The immediate failing workflow was a disposable Android 37 emulator with exact E01 APKs; no real-phone result follows from it.

Acceptance criteria: (1) SHADOW `OneTimeWorkRequest` builds on SDK 23+ with `requiresDeviceIdle` and `requiresBatteryNotLow`, without an explicit backoff call; (2) non-idle authoritative work retains `BackoffPolicy.LINEAR` and 30-second delay; (3) unique candidate work name, `ExistingWorkPolicy.KEEP`, input session ID, downstream worker/deadline/mode behavior, auto-save gate and zero-write safety remain unchanged; (4) focused request-construction tests cover SHADOW and authoritative modes, including an Android 37 emulator selection when feasible; (5) Java 17 unit/build and candidate invariant checks pass on the accepted worktree; (6) only the scheduler hunk and accepted tests/docs are committed and independently verified at the exact commit.

Non-goals: No fixture repair, OCR/VLM/parser change, deadline redesign, WorkManager retry redesign, Coupon mutation, automatic-save opening, user-10/device action, production E2E, broad emulator campaign, or remote publication.

Risk class and release target: HIGH; a local task commit and independent exact-commit Tester decision. Rollback or containment: revert only the task commit if request construction or scheduling safety regresses; keep SHADOW zero-write and automatic-save gates closed. The E02 missing five regression PNGs and its uncompleted Coupon-write assertion remain separate blockers.

## Ownership and delivery

The owning production hunk is `WorkManagerCandidateProcessingScheduler.enqueue` in `app/src/main/kotlin/com/example/coupontracker/data/processing/RoomCouponProcessingCoordinator.kt`. The existing dirty changes elsewhere in that file belong to other work and are excluded from this commit. Focused Robolectric and Android instrumentation tests inspect constructed requests while mocking `WorkManager`, so they enqueue no real worker and touch no Coupon row. The companion [knowledge-base postmortem](../../knowledge-base/detailed/shadow-idle-backoff-postmortem.md) records the failure and remaining proof gap.

Working branch: `feature/qwen-multi-coupon-extraction`; starting HEAD `b59589745951ab779d7ecd16806e4a696be32dcb`. Local commit only; publication NO, merge NOT AUTHORIZED, cleanup PRESERVE. Exact-commit Tester review follows. MCP status: failed for this checkout because codebase-memory-mcp reported `project not found or not indexed`; targeted source and runtime evidence were used instead.

## Delivery integrity correction for 2296e9e

Commit `2296e9e` incorrectly stated `canary device execution not run because its external PNG is absent`. The canary image is tracked at `app/src/androidTest/assets/canary/cred_kapiva_strength_stamina_40off.png`; its SHA-256 is `0d119d81e6fb79f4fc6d0a950759a5fea0b0c56e13a8e43797d6daa17438ac77`, matching `candidate_regression_manifest.json`. Developer device execution was NOT RUN, with no inferred reason. That commit also gave the new JUnit test a non-Unit expression body; the child correction makes the test explicitly return Unit. Neither correction changes production scheduling behavior.

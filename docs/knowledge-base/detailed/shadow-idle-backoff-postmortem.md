# SHADOW idle work-request backoff failure

Date: 2026-11-03.

Files changed: `RoomCouponProcessingCoordinator.kt` scheduler hunk, focused JVM and Android request-construction tests, the product spec, and this postmortem.

Why: The E02 disposable Android 37 emulator ran the candidate SHADOW instrumentation selection once. Its scheduler threw `IllegalArgumentException: Cannot set backoff criteria on an idle mode job` before the test reached candidate settlement or its zero-Coupon-write assertion. The source calls both `setRequiresDeviceIdle(true)` and `setBackoffCriteria(LINEAR, 30s)` for SHADOW.

Incident/failure: A durable candidate session was accepted, but constructing its WorkManager request failed at enqueue. The instrumentation test errored, so no SHADOW success or Coupon-write result was proven.

First loss: Work-request construction in `WorkManagerCandidateProcessingScheduler.enqueue`, before worker execution or Coupon persistence.

Root cause: The scheduler applies explicit linear backoff to every mode, including SHADOW work constrained to device idle. The observed Android 37 WorkManager/JobScheduler path rejects that combination. The failure is local to candidate scheduling; the E02 missing external PNG fixtures are separate.

Why previous process missed it: Existing coordinator tests use a mocked scheduler and proved mode routing, but did not construct the actual constrained `OneTimeWorkRequest` on SDK 23+. The UI Compose emulator tests failed in Espresso setup for a different Android 37 compatibility reason and could not expose this path.

Prevention added: Apply explicit linear 30-second backoff only to non-idle modes. SHADOW still requires device idle and battery not low. Focused tests capture SHADOW and authoritative requests without running workers, assert constraints and authoritative backoff, and exercise construction on Robolectric SDK 33 plus an Android instrumentation selection when feasible. Unique work identity and `KEEP` remain unchanged.

How good it is: Good, pending exact-commit independent Tester proof and Android 37 instrumentation result. The code change is one conditional around an existing builder call; no new scheduling abstraction or mutation path is introduced.

Remaining prevention gap: E02's candidate SHADOW fixture test stopped before its zero-write assertion, and five external regression PNGs were missing. A separate, approved emulator or device scenario must prove candidate settlement and zero Coupon writes. This repair does not prove D recovery, retained-real-coupon smoke, production import/extraction/save E2E, or automatic-save eligibility.

Tests/evidence: E02 normalized result SHA-256 `964abb3c38ec4fbee1f781b548a7c69ab830790627ea63904d2853830d0ce837`; focused scheduler JVM test, candidate invariant script, Java 17 unit/build checks, and exact-commit Tester review are recorded in the task handoff. Follow-up owner: orchestrator/Tester for exact-commit proof and separately scoped E02 fixture and candidate safety validation.

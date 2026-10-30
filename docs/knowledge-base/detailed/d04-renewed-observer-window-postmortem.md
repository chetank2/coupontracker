# D04 RENEWED observer-window postmortem

Date: 2026-10-30

Incident: The one-shot D04 S06 `RENEWED` device row failed during cold-process observer registration. Its instrumentation result was `D_OBSERVER_WINDOW` at `DWorkerIdentity.registration`; the row and S06 identity are consumed. The other three recovery rows were not run.

Impact: The four-row recovery campaign has no D-row PASS. This failure does not establish a coupon mutation or a production extraction result. A later, separately authorized P02 read-only preservation run independently recovered the privacy-safe baseline: seven retained coupon rows, SHA-256 `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`. P02 containment and final device/listener evidence were sealed. The retained-real-coupon smoke launch is `NOT RUN` until its own reviewed packet and authorization.

First loss: After the host armed the original WorkSpec and killed the target process, the cold observer reached `DWorkerIdentity.registration` with less than the required 10,000 ms before the WorkSpec deadline. The original creation-to-deadline interval was 26.023 seconds. The frozen harness checks `deadline - System.currentTimeMillis() >= 10_000L` and threw `D_OBSERVER_WINDOW`; JUnit failed before the row could provide recovery proof.

Root cause: The device-harness timing boundary did not reserve enough of the fixed deadline for process death and cold observer startup before registration. The available evidence proves the insufficient remaining window at registration. It does not allocate the elapsed time among host invocation, target process start, Android context initialization, manifest measurement, WorkManager database open, input parsing, and registration query.

Why the previous process missed it: Offline bounds and lifecycle tests established host containment and fixed D command semantics. They did not measure the cold-device path from WorkSpec creation through observer registration under the actual device startup cost.

Rejected causes: This is not an admission or host supervisor containment failure: S06 admitted the device, and the row lifecycle and guardian/client evidence showed the process group contained after the instrumentation error. It is not proof that the worker recovered, that any coupon was edited, or that production import/extraction/save E2E ran. The presently available transcript does not support blaming any one startup segment.

Prevention added: Any successor diagnosis must use privacy-safe, content-free monotonic markers for host invocation, target process start, target context ready, manifest measurement begin/end, database open begin/end, registration query begin/end, remaining deadline milliseconds, and JUnit outcome. Compare these markers with the exact WorkSpec creation/deadline evidence before revising the harness timing contract. Require a fresh Planner packet, independent review, and new one-shot authorization before another D row. Keep automatic saving closed and user 10 disabled and untouched.

Remaining prevention gap: The responsible startup segment and a safe revised deadline are unknown. No D recovery row may be replayed from S06; future D work remains blocked pending timing diagnosis. A separate smoke launch can establish only app-start stability, not D recovery or production E2E.

Evidence: Frozen harness commit `e891a3184b69f00a0c244b46a8908e9283970108`, `CandidateProductionDeadlineRecoveryInstrumentedTest.kt` `DWorkerIdentity.registration`; S06 `row-01/observed.txt` SHA-256 `b47adbefec92bda7dc66a4610d3713b4601c30fd34721f15f5396b9e6f79df2d`, lifecycle SHA-256 `3cca2be8a0cf00f798183e325acf8f8c725cc6d66a11bcea29cd0e897db16791`, guardian SHA-256 `2cf8a4e3175783e049270b676ef625d1becfc31b2b59b0a9c6ee7fb6eb717ca7`, and client SHA-256 `17c94e2350c567c17e4f9fac9f0c72dcd0e72399f753b59511b9243739defec2`. P02 `baseline.ok` SHA-256 `8abdf042aebc3652c6b60e0e633d0c0cf406a83a4293ae8ba7e24424eb0334d2`, `final.ok` SHA-256 `aa81f8fd1e48050b86ddaf395f5b24f3c6bf22cf81e3610b8451a04ec9dab642`. The independent Tester owns acceptance of these artifacts and this record.

How good it is: This postmortem preserves the proven failure boundary and follow-up measurements without claiming a timing fix. No app or harness code changes are made here.

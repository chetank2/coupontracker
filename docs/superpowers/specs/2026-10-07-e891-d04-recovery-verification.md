# D04 Recovery Verification: Product Intent and Evidence Gate

Revision: 1 (offline specification; execution packet blocked)

Title: Once-only D04 recovery and retained-coupon verification
Owner: CouponTracker orchestrator; Developer owns a separately accepted device execution packet; Tester owns independent review
Date: 2026-10-07
Product Intake provenance: User's current-status and remaining-steps packet, plus the prior D03 independent failure seal recorded in the local session transcript at ordinals 37528–37530. The original D03 verification file and accepted preparation bytes are absent; the transcript reports SHA-256 `169e4f6b5a0b50084b33f50fe4212c83bebb40ce5911ddb01afe64034d2f3b16`, which cannot now be recomputed from the missing file.
User problem: D03 was consumed when the phone disconnected at D admission, leaving four recovery rows, coupon-preservation comparison, and the real-coupon app smoke launch unverified.
User-visible outcome: A newly authorized, once-only D04 run proves the four recovery cases, preserves the seven retained coupons, and shows that the existing app launches stably without exposing or editing coupons.
Primary user/workflow: User 0 on the already-installed target and matching test packages; four deadline/restart recovery rows, followed by a privacy-safe coupon comparison and one noninteractive `MainActivity` launch.
Severity or business value: HIGH because the run touches a physical phone with retained real coupons and one-shot evidence authority.
User story: As the coupon owner, I want the remaining recovery behavior checked without losing, exposing, or changing my retained coupons.

## Scope and acceptance

In scope: Review the exact immutable D03 preparation and failure artifacts when recovered; prepare a fresh D04 identity and execution packet; obtain explicit D04 device authority; admit the device; execute only the four selectors below once each and in order; independently review D evidence; compare privacy-safe retained-coupon baselines; perform one noninteractive app launch; independently seal the outcome.

Required row order:

1. `RENEWED`
2. `CANDIDATE_RENEWED`
3. `DUPLICATE_LAYOUT_DEADLINE`
4. `SEQUENCE_RESTART_AFTER_TERMINAL_REDUCTION`

Acceptance criteria:

1. Before execution, the recovered immutable D03 inputs are byte-verified, a fresh D04 identity and reviewed packet name exact artifact hashes, device/package identities, selectors, actions, stop rules, and authority. Missing bytes block packet generation and device execution.
2. Admission proves exactly the authorized connected, unlocked device, user 0, installed target and test package identities, and unchanged retained-data baseline. Any mismatch stops before a row; the already-installed test APK is not reinstalled merely to proceed.
3. Each of the four selectors runs once in the stated order and has its own semantic assertion, JUnit result, containment result, successor-baseline proof, and zero unsafe Coupon writes. A failure consumes D04; no row is retried.
4. Final device listing and ADB listener evidence match the admitted identity. An independent Tester reviews each D row and returns `READY` before coupon-preservation checks proceed.
5. The post-D privacy-safe baseline reports seven Coupon rows and SHA-256 `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`, matching the pre-D baseline, with independent preservation review. Record count and digest only, never coupon contents.
6. One retained-real-coupon app smoke launch of `MainActivity` proves stable PID, foreground focus, and absence of crash without coupon interaction. An independent final review seals the evidence.

Acceptance tests: Immutable-artifact hash verification; reviewed D04 packet and explicit authorization check; exact admission; per-selector semantic/JUnit/containment/successor and zero-write checks; final device/listener comparison; independent D-row review; count/digest comparison; one PID/focus/crash smoke observation; independent final seal. Device claims remain `NOT RUN` until performed on the authorized phone.

Non-goals: Reinstalling either APK; replaying D03, `PREPARATION`, or `RESTART_AFTER_EXPIRY`; touching user 10; inspecting private coupon content; importing, creating, editing, or saving Coupons; opening automatic save; source or build changes; production import/extraction/save E2E; publication, merge, cleanup, or wider device maintenance.

Impacted surfaces: Device-only recovery instrumentation and read-only privacy-safe evidence; installed app launch. No product UI or production source change in this specification.
UX states: Existing app starts and retains foreground focus; no coupon screen interaction or content capture is accepted.
Data or architecture impact: No intended Coupon mutation. Existing seven-row count/digest is the integrity oracle; it is not a substitute for missing immutable execution inputs.
Evidence/analytics needed: Artifact hashes, admission identity, per-row semantic/JUnit/containment/successor results, final listing/listener state, pre/post count and digest, PID/focus/crash observation, and independent review records. Keep coupon values and private content out of evidence.

## Existing identities and hard gate

Previously reported device: `ZD2226NNY9`, moto g82 5G, API 33, user 0. User 10 remained disabled and untouched. Previously reported target commit/tree: `f8e6a64279973fb0c18602931a889763450a38f2` / `fa1003eeb39d34405bb2c1e76fffc66ebb5d8c45`. Harness commit/tree: `e891a3184b69f00a0c244b46a8908e9283970108` / `7471564d014e1643f8a64c9861d21505afd44e4b`. Installed target APK was reported as SHA-256 `18e3e819cff88e3e815c9a2424c7b53fe2a087d5100bb7502df5972721af44c3`, versionCode `10129`. The matching test APK was reported installed with SHA-256 `cf4da4a93badaaa9233f8dcfbeff10b6f8416c93bab7f6de5cd7894d7e53c970`, package `com.example.coupontracker.test`, runner `com.example.coupontracker.HiltTestRunner`. These are prior claims to verify at fresh admission, not authority to mutate the phone.

The former `/private/tmp/ct-e891-d-successor-20261001-r01` root, including the accepted D03 plan bytes and `41-d03-d-tester/verification.txt`, is absent. The proposed `/private/tmp/ct-e891-d04-recovery-20261007-r01` root is also absent. Neither an execution plan, manifest, authorization hash, nor device artifact may be recreated from this spec, metadata, hashes, or the transcript. Recover the exact immutable source bytes and obtain independent review first. If they cannot be recovered, executable D04 preparation is `BLOCKED`; escalate for a newly scoped, independently reviewed design rather than claiming continuity.

Risk class: HIGH
Risk rationale: Retained real Coupon rows and one-shot device work make a stale identity, accidental replay, or uncontained mutation consequential.
Release target: Local D04 evidence seal only, after a separate reviewed execution packet and fresh explicit authorization.
Rollout or release plan: Offline spec now. Future execution proceeds through exact-artifact review, fresh D04 identity/authority, admission, four ordered rows, independent D review, coupon comparison/review, one smoke launch, and final independent seal.
Rollback or containment: Stop on the first mismatch, disconnect, identity drift, failed row, or unexpected Coupon delta. Preserve partial evidence and mark D04 consumed. No retry, reset, cleanup, reinstall, force-stop, reboot, or ADB restart is authorized by this spec. A later recovery action needs a separate reviewed plan and authority.

## D03 postmortem and prevention

- Incident/failure: The phone disappeared at D03 admission; no D recovery row ran. D03 was sealed as a consumed, no-retry attempt.
- First loss: Device presence/authorization at admission, before the first recovery selector.
- Root cause: Physical/device connection loss at admission is observed; the underlying disconnect mechanism is unknown from the surviving transcript. Do not infer a cable, host, or Android cause.
- Why previous process missed it: The disconnect happened after preparation and test APK installation. Preflight preparation could not prove continued presence at later admission. The missing immutable D03 artifacts now prevent byte-level continuity review.
- Prevention added: Fresh identity and authorization for D04, exact admission, stop-first-mismatch, no retry after consumption, and mandatory byte-verified source artifacts before any executable packet.
- Remaining prevention gap: Recovering the missing immutable D03 preparation/evidence bytes and independently reviewing a concrete D04 packet. Connection stability remains unproven until fresh admission and execution.

## Repository delivery and decision record

Persisted spec path and revision: `docs/superpowers/specs/2026-10-07-e891-d04-recovery-verification.md`, revision 1.
Repository and remote: Local `/Users/C/Documents/coupontracker-qwen`; remote publication is out of scope and remote identity is not asserted.
Starting branch and exact base SHA: `feature/qwen-multi-coupon-extraction` at `616b9407be99d71829240a190031d459d08a1fd9` for this offline spec edit; verify at commit time.
Working branch and target base branch: Reuse the current local branch for this spec only; no target base branch or PR is selected.
Publication requested: NO
Publication authorization state/source/exact scope: Not granted; no push or PR action.
PR title/body/draft state/labels/linked issue: Not applicable.
Required CI checks and policy source: None for local documentation-only delivery; independent Tester checks the exact commit and spec against the accepted packet. Remote policy has not been inspected.
Required reviewers/code owners and review policy: Independent project Tester for local acceptance; remote review policy has not been inspected.
Merge method and eligibility: Not selected; merge out of scope.
Merge authorization state/source/exact scope: Not granted.
Post-merge verification owner/plan: Not applicable.
Branch cleanup: PRESERVE.
Open questions: Where are the immutable accepted D03 preparation and failure bytes, and can their identity be independently verified?
Bounded assumptions for non-material gaps: The prior device/APK identifiers and seven-row digest are leads for fresh verification, not current-state claims.
Materially missing intake that blocks work: No Product Intake field is missing for this spec. The immutable D03 source bytes are missing and block executable D04 packet creation.

Knowledge-base decision: No separate knowledge-base edit for this planning-only document; there is no code change. This spec itself retains the D03 failure lesson and prevention gate. Automatic save and production E2E remain outside this work.

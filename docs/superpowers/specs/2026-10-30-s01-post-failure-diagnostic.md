# S01 follow-up retained-coupon smoke

Identity: `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-S02-20261030-R01`
Revision: 4 (direct no-PS retained-coupon smoke gate)
Date: 2026-10-30
Owner: CouponTracker device-verification workflow
Risk class: HIGH — this workflow may launch the installed app that holds seven retained real coupons, after S01 already consumed one launch. It must protect user data and one-shot evidence boundaries.

## Product Intake and decision

Product Intake provenance: The user's request to continue retained-coupon verification; revision-4 D04 recovery spec at `e6f513eabae1106ed97fd9214632fd68f07634d0`; S01's independently sealed failed smoke; D02's independently sealed current-state result; revision-3 topology spec at `b604f3569922d255a6f4a2a45a3f53742b0ab4cf`; D03's independently sealed topology diagnostic; and the accepted Planner S02 direct-smoke packet. This document persists intent. It does not authorize a phone command.

User problem: D03 reported `PROCESS_GRAMMAR_UNREADABLE` because both broad `ps -A -o PID,NAME` snapshots failed its parser, and no raw rows or grammar detail were retained. Its separate target `pidof`, UID, corrected `/proc/<pid>/stat`, and focus evidence was stable across two observations at least five seconds apart. The broad process-map gate was unnecessary for proving a main-process smoke launch, so the retained-real-coupon smoke result remains unproven.

User-visible outcome: After a fresh exact packet review and authorization, perform at most one new noninteractive `MainActivity` launch if prelaunch state is absent or background. Verify the resulting main process identity and resumed activity twice at least five seconds apart, with no target crash in a nonce-anchored main-buffer window, while retaining all seven coupons. If the app is already resumed, stop without a launch and report that state separately.

Primary user/workflow: User 0 on serial `ZD2226NNY9`, moto g82 5G API 33, with the already-installed target/test APKs and P02's seven retained Coupon rows. The owner wants one privacy-safe app smoke result, not import/extraction/save E2E.

Severity or business value: S01's packet command bug and D02/D03's broad process predicates delayed basic retained-coupon launch proof. S02 narrows the required process evidence to target main PID/UID/startTicks and focus without losing crash containment or privacy.

User story: As the device owner, I want one reviewed app launch only when it is not already resumed, followed by stable main-process and focus proof without inspecting or editing my coupons.

In scope: Prepare a fresh, independently reviewed, once-only S02 packet; after fresh exact S02 authorization, perform normalized device/user/package admission, prelaunch target/test PID and focus checks, one conditionally allowed MAIN/LAUNCHER `am start`, bounded main-buffer crash monitoring, two postlaunch main identity/focus observations, final device/listener verification, and independent runtime review. No broad `ps` command is part of admission, prelaunch, launch, observation, finalization, or evidence.

Non-goals: No D recovery selector, coupon content read, screenshot, navigation beyond the fixed launcher intent, import, edit, save, auto-save opening, install/reinstall, force-stop, reboot, ADB restart, user-10-targeted command, production extraction E2E, replay of S01/D02/D03, or retry within S02. An S02 smoke result cannot close the four D recovery rows or production E2E.

Impacted surfaces: Host-side one-shot smoke runner and normalized evidence only. No Android source, Room data, model, or production behavior change.

UX states: `PRELAUNCH_ALREADY_RESUMED_NO_LAUNCH` is a no-launch stop, not a smoke pass. A successful launch yields exactly one of `SMOKE_PASS_COLD`, `SMOKE_PASS_WARM`, or `SMOKE_PASS_HOT`, matching launch output and prelaunch state. Failure categories cover admission/identity, launch grammar/status/state mismatch, target/test PID, proc identity, focus, target crash, anchors, privacy/bounds, timeout, and containment. The offline packet must freeze deterministic content-free failure codes and their precedence before device authority.

Data or architecture impact: None on Coupon data. Only normalized PID/UID/startTicks, exact component/resumed booleans, launch-state enum, anchor timing/counts, target-crash count, transport byte counts, and final identity may persist. Raw package, process, `/proc`, dumpsys, logcat, stdout/stderr bytes, and their hashes remain transient in bounded memory. User 10 is checked only through global listing and remains disabled and untouched.

## Frozen D03 evidence and interpretation boundary

D03 `topology.result.json` SHA-256 is `58d904cb3e4e3209f591c49a8e4abcb6d99681565bcdb4dda903c69f5b08d490`; its independent runtime review SHA-256 is `52ab71b2b25e0c8ef9efcd7ac72de6f05bbabcaa31af0d80df36535a9c1f35e7`. The sealed result is `PROCESS_GRAMMAR_UNREADABLE`. Both `ps` parses recorded only `ps_error: true` and no raw map. Separately, both observations recorded main PID `27704`, UID `10574`, state `S`, startTicks `240252660`, background focus, absent test process, and a five-second-or-longer interval; final device/listener and host cleanup passed. These historical values show D03's main-identity evidence was stable, but they do not establish current phone state, prove absence of auxiliary processes, or certify a smoke launch.

The pinned installed target APK SHA-256 remains `18e3e819cff88e3e815c9a2424c7b53fe2a087d5100bb7502df5972721af44c3`. P02's preservation seal SHA-256 `aa81f8fd1e48050b86ddaf395f5b24f3c6bf22cf81e3610b8451a04ec9dab642` reports seven Coupon rows and digest `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`. R03 independently proved main-buffer marker grammar; its runtime review SHA-256 is `8fe3ae48011bce33ff486bd9f1b9a6afc24a5d5d7c019a4e30a0896d999e9437` and `logfmt.ok` SHA-256 is `b2d13b1b084d762936dbbc3f4a4d132677718b4de86eeb247a5575cdb667f9fe`. S01's independent runtime-failure review SHA-256 is `80a6c336edd584d53f5925c9b216e1f651e1778684efbc062ff83c05029ce5f2`. S01, D02, and D03 are consumed and cannot be retried.

## Required S02 packet and result contract

Fresh identity: `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-S02-20261030-R01`. Fresh root: `/private/tmp/ct-e891-d04-post-s06-retained-coupon-smoke-s02-20261030-r01`. The packet must pin this revision, P02/R03/S01/D02/D03 seals and installed package identity; provide fixed exact argv, caps, source hashes, normalized parsers, lifecycle proof, and one-shot markers. It must independently reach offline Tester `READY`, then receive fresh exact S02 device authorization that acknowledges S01 already launched once. No previous authority or D03 result opens S02 automatically.

A hard 90-second campaign deadline covers admission through final containment; one launch command has a 20-second cap. The packet freezes the inherited bounded short-command and collector caps before authority. Client and independent guardian monitor each gated short-command PGID and the main-buffer collector PGID, tolerate single-monitor SIGTERM/SIGKILL, and prove no live child at completion. The packet must stop at the first identity, bounds, privacy, timeout, grammar, or containment failure and mark the one-shot attempt consumed. No command or launch is retried.

Admission: Existing ADB listener and exact one `ZD2226NNY9` device; model moto g82 5G, API 33, current unlocked/awake user 0; global user listing proving user 10 present/disabled/parented to user 0 with no extras; unchanged installed target/test package paths, version, signer/build identity, and test runner. No `ps` argv or user-10-targeted command.

Prelaunch: Fixed target and test `pidof` plus package-scoped focus query. If the target is present, use `run-as com.example.coupontracker id -u`, `run-as com.example.coupontracker /system/bin/toybox stat -c %u /proc/<pid>`, and corrected `run-as com.example.coupontracker /system/bin/toybox cat /proc/<pid>/stat` to normalize main UID/PID/state/startTicks. Test PID must be absent. If exact `MainActivity` is already resumed, record `PRELAUNCH_ALREADY_RESUMED_NO_LAUNCH`, perform final device/listener and guardian checks, and stop before any collector, marker, or launch. If target is absent or the exact activity is background, proceed only after current identity and focus pass.

Launch path: Start one R03-supported main-buffer collector with exact filters `CT_SMOKE_FMT:I AndroidRuntime:E *:S`, bounded in-memory output, and nonce-anchored default-main `MAIN`/`END` markers. After `MAIN` is seen, invoke exactly once:

`/Users/C/Library/Android/sdk/platform-tools/adb -s ZD2226NNY9 shell am start --user 0 -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.example.coupontracker/.ui.activity.MainActivity`

Require one `Status: ok`, exact `Activity: com.example.coupontracker/.ui.activity.MainActivity`, `Complete`, and exactly one `LaunchState: COLD`, `WARM`, or `HOT`; reject Error, Warning, Exception, security denial, malformed or duplicate lines. Prelaunch absent permits only COLD; prelaunch background permits only WARM or HOT. No extras, data, or other intent are allowed.

Postlaunch: Observe A and B at least five host-monotonic seconds apart. Each uses fixed target/test `pidof`, target `run-as ... id -u`, target toybox UID ownership stat of `/proc/<pid>`, corrected target toybox `cat /proc/<pid>/stat`, and `/Users/C/Library/Android/sdk/platform-tools/adb -s ZD2226NNY9 shell -T -n dumpsys activity activities com.example.coupontracker`. Require test PID absent; exactly one target main PID; equal positive UID, matching proc PID and positive startTicks; identical main `(PID, UID, startTicks)` across observations; and unique `u0` resumed exact `MainActivity` in both. No `ps` command, auxiliary-process enumeration, screenshot, or Coupon read is needed to prove this narrowed main-process smoke. Send target PID/UID to the guardian once; write `END` with the same 32-lowercase-hex nonce. Require exactly two ordered anchors and zero target `AndroidRuntime:E` events between them. Final device listing and existing listener must match admission, and guardian must prove containment/reap before a success seal.

The success result is exactly `SMOKE_PASS_COLD`, `SMOKE_PASS_WARM`, or `SMOKE_PASS_HOT`. A pre-resumed stop is exactly `PRELAUNCH_ALREADY_RESUMED_NO_LAUNCH`. Any failure is a fixed content-free packet code with normalized command ID/exit/byte counts and no raw text; a failure is not a smoke pass. A passed S02 launch proves only stable retained-coupon app startup/focus/no fresh target crash within its bounded window. It does not prove D recovery, coupon import/extraction/save E2E, or continued coupon integrity beyond P02's prior baseline.

Acceptance criteria: (1) exact S02 offline packet independently `READY` and fresh S02 authority before phone action; (2) admitted device/user/APK/P02 lineage stable and user 10 untouched; (3) no `ps` argv anywhere; (4) pre-resumed state stops with no collector/launch and final identity; (5) absent/background state permits only one fixed launch with correct COLD or WARM/HOT grammar; (6) two stable postlaunch main identity/focus observations at least five seconds apart, ordered anchors, zero target crash, final identity, and no live helper; (7) only normalized privacy-safe mode-0600 evidence; (8) independent Tester seals exact runtime result.

Acceptance tests: Offline fixed-argv negative audit for any `ps`, launch cardinality, pre-resumed no-launch branch, absent/background launch-state matrix, duplicated/malformed launch output, PID/UID/startTicks drift, test PID presence, ambiguous focus, anchor reorder/duplicate, target crash, private-string leakage across success/failure, output caps/timeouts, client/guardian SIGTERM/SIGKILL and descendant containment, five-second spacing, and lineage. Runtime proof requires exact current device/package identity and independent result review. Source or host tests alone cannot establish phone behavior.

Evidence needed: S02 packet source/command/lineage hashes, independent offline review, fresh exact authorization, normalized admission and prelaunch result, launch state or no-launch stop, two postlaunch observations and timing where applicable, anchor/crash counts, final identity, lifecycle, and independent runtime review. No coupon values, raw process/log/package text, or raw transport hash.

## D03 evidence-boundary postmortem and future decision

- Incident/failure: D03 sealed `PROCESS_GRAMMAR_UNREADABLE` after both broad PS snapshots failed parser grammar; a process-topology success result was unavailable, delaying the retained-coupon smoke.
- First loss: The D03 packet required `ps -A -o PID,NAME` grammar even though independent main PID, UID, corrected proc stat, and focus evidence was sufficient for the narrower smoke objective.
- Root cause: An unnecessary broad-process parser dependency at the smoke-evidence boundary. The exact device PS formatting difference is unknown because raw rows were discarded; no auxiliary-process or app defect is proven.
- Why previous process missed it: Synthetic PS grammar tests did not cover the device's actual formatting, and normalized evidence retained only `ps_error: true` instead of the rejected grammar category.
- Prevention added: S02 excludes all PS commands and checks only current main identity, focus, and nonce-anchored target crash with fixed bounded parsers. It retains content-free failure categories without private raw output.
- Remaining prevention gap: An optional separately scoped host/device PS-format investigation may explain D03's grammar, but S02 will not claim process topology. S01's launch window remains unrecoverable; D rows and production E2E remain unproven.

Decision: If prelaunch MainActivity is already resumed, stop as `PRELAUNCH_ALREADY_RESUMED_NO_LAUNCH` and plan a separate no-launch stability review if desired. If prelaunch is absent/background and fresh exact S02 authority is granted, one new launch is permitted despite S01's historical launch. Any failed S02 attempt consumes S02 and requires a new reviewed plan and authority. A pass closes only the scoped retained-coupon app smoke gate.

## Delivery and knowledge decision

Release target: Local S02 retained-coupon smoke evidence seal after exact offline packet review and fresh S02 device authorization.
Rollout: Commit revision 4; prepare fresh offline S02 packet; obtain independent packet `READY`; obtain fresh exact authority; run once conditionally; independently review result; plan D recovery and production E2E separately.
Rollback or containment: Stop on first mismatch, disconnect, privacy/bounds failure, target crash, or live helper. Preserve partial evidence and mark S02 consumed. No retry, reset, cleanup, ADB restart, force-stop, or second launch is authorized here.
Persisted spec path and revision: `docs/superpowers/specs/2026-10-30-s01-post-failure-diagnostic.md`, revision 4.
Repository and remote: Local `/Users/C/Documents/coupontracker-qwen`; remote publication is out of scope and remote identity is not asserted.
Starting branch and exact base SHA: `feature/qwen-multi-coupon-extraction` at `b604f3569922d255a6f4a2a45a3f53742b0ab4cf`.
Working branch and target base branch: Current local branch only; no PR base selected.
Publication requested: NO. Publication authorization: NOT GRANTED.
PR title/body/draft/labels/issue: Not selected. Required CI and review policy: Local docs-only check plus independent Tester exact-commit review; no PR CI is selected.
Merge method and eligibility: Not selected. Merge authorization: NOT AUTHORIZED.
Post-merge verification: Not applicable. Branch cleanup: PRESERVE.
Open questions: Current prelaunch main PID/focus and whether launch state is COLD, WARM, or HOT. D03's raw PS grammar is unrecoverable from its seal.
Bounded assumptions: P02 preservation, R03 main-buffer format, and S01/D02/D03 reviews are prior seals; S02 must verify lineage and current device identity again.
Materially missing intake: None for this planning revision. S02 phone action remains blocked pending exact packet review and fresh authority.

Knowledge-base decision: No separate KB edit for this docs-only revision. This persisted spec records D03's first loss, rejected inferences, prevention, and remaining gap. MCP status: failed — codebase-memory-mcp did not have an indexed project in this campaign; frozen source and immutable runtime evidence supply targeted proof.

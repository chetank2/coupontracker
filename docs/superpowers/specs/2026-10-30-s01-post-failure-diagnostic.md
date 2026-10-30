# S01 post-failure state diagnostic

Identity: `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-STATE-D02-20261030-R01`
Revision: 2 (D01 retired unexecuted after incorrect root-cause documentation)
Date: 2026-10-30
Owner: CouponTracker device-verification workflow
Risk class: HIGH — S01 launched the real-coupon app once, its current process state is unknown, and a follow-up must preserve private data and one-shot boundaries.

## Product Intake and decision

Product Intake provenance: The user's request to continue retained-coupon verification; the revision-4 D04 recovery specification at `e6f513eabae1106ed97fd9214632fd68f07634d0`; the independently reviewed S01 packet and runtime failure; the independent D01 specification review that found the wrong argv claim; and the accepted Planner D02 correction. This document persists intent only. It grants no phone authority.

User problem: S01 completed admission and its sole `MainActivity` launch, then stopped at observation A command sequence 24. Revision 1 described that command as `cat /proc/{pid}/stat`. The frozen S01 source actually built `proc='/proc/'+str(pid)` and passed that directory to `run-as com.example.coupontracker cat`. Its code `SHORT_STDERR` retained neither command exit nor stderr text. The command-construction error is proven; the exact stderr text and current app state are unknown.

User-visible outcome: A fresh read-only D02 state result identifies whether the target process is absent, stably resumed, stably in the background, drifting, or unreadable through the corrected `/proc/{pid}/stat` probe. It informs a later separately reviewed smoke decision without a second launch or coupon interaction.

Primary user/workflow: User 0 on the already admitted `ZD2226NNY9` moto g82 5G (API 33), with P02's seven retained Coupon rows. The device owner needs a current-state diagnosis after S01's consumed launch.

Severity or business value: The packet's wrong process-stat argv blocked the retained-coupon smoke proof. The diagnosis prevents an unsupported relaunch or a false claim that the app crashed.

User story: As the device owner, I want the current target process and focus classified with the corrected stat-file command so that any later smoke plan accounts for the launch already consumed by S01.

In scope: Define a fresh, separately reviewed, one-shot D02 packet. Once it has independent `READY` and fresh exact D02 device authorization, admit the same device, user 0, installed target/test identities, and P02 lineage; inspect target/test PIDs; if target is present, read its UID, corrected stat file, process inventory, and package-scoped focus; if absent, check focus only; and prove final device/listener identity. Persist normalized, content-free evidence.

Non-goals: No launch or relaunch, logcat, marker, force-stop, navigation, screenshot, coupon contents or access, import, edit, save, install or reinstall, user-10-targeted command, D selector, automatic-save opening, production extraction E2E, reset, cleanup, or retry. D02 cannot reconstruct S01's launch window or turn S01 into a smoke pass.

Impacted surfaces: A future host-side bounded ADB diagnostic packet and normalized evidence only. No Android source, app UI, Room data, model, or production behavior changes.

UX states: Report only one of the five exact D02 results below. There is no product UI action. If absent, skip all target-owned `/proc` and UID probes and require focus not resumed. If present, prove stable process identity and classify resumed versus background. Any drift or corrected-stat failure stops the current-state proof.

Data or architecture impact: None on app data. Raw package, process, `/proc`, dumpsys, stdout, and stderr bytes remain transient in bounded memory and are never persisted, printed, or hashed. User 10 is checked only through global user listing and remains disabled and untouched.

## D01 retirement and D02 contract

D01 identity `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-STATE-D01-20261030-R01` is `RETIRED_UNEXECUTED_INCORRECT_ROOT_CAUSE`. No D01 packet or device attempt may be run under revision 1. Its comparative original/absolute probe design and nine-result enum are superseded; they must not be used as D02 acceptance criteria.

D02 identity is `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-STATE-D02-20261030-R01`; its fresh root is `/private/tmp/ct-e891-d04-post-s06-retained-coupon-smoke-state-d02-20261030-r01`. A reviewed packet must pin P02 preservation, R03 log-format evidence, S01 offline and runtime failure artifacts, and this revision by SHA-256. The packet has a 60-second hard deadline, one invocation per fixed command, no retry, no ADB start-server, and a client plus independent guardian that proves no live helper after each command and at completion. It stops on identity drift, disconnect, output overflow, timeout, malformed grammar, privacy breach, or failed containment.

Admission requires exactly serial `ZD2226NNY9`, model moto g82 5G, API 33, current unlocked/awake user 0, user 10 present/disabled/parented to user 0 through global listings, installed target/test package identity unchanged, existing ADB listener, and test PID absent. Target PID may be absent or exactly one positive PID. No user-10-targeted command is allowed.

If the target is present, the exact read-only observation order is target `pidof`, test `pidof`, `ps -A -o PID,NAME` before, `run-as com.example.coupontracker id -u`, `run-as com.example.coupontracker /system/bin/toybox stat -c %u /proc/<pid>`, corrected `run-as com.example.coupontracker /system/bin/toybox cat /proc/<pid>/stat`, `ps -A -o PID,NAME` after, then package-scoped `dumpsys activity activities com.example.coupontracker`. Every device command is prefixed by `/Users/C/Library/Android/sdk/platform-tools/adb -s ZD2226NNY9 shell -T -n`. The pre/post process maps must both be exactly `{pid: com.example.coupontracker}` with no child/test process. Both UID results must be positive and equal; the stat-file PID must match the observed PID, its state must satisfy the reviewed grammar, and startTicks must be positive. Focus must be normalized as exact `MainActivity` resumed or background, never inferred from a launch transcript.

If the target is absent, require test PID absent, run only package-scoped focus after the PID checks, require `MainActivity` not resumed, and skip UID, stat, and target process-map probes. Both branches end with exact device-listing and existing-listener checks matching admission. No process is signaled.

The D02 result enum is exactly:

- `TARGET_ABSENT`
- `TARGET_PRESENT_STABLE_RESUMED`
- `TARGET_PRESENT_STABLE_BACKGROUND`
- `TARGET_PROCESS_DRIFT`
- `CORRECTED_PROC_STAT_UNAVAILABLE`

`TARGET_PROCESS_DRIFT` owns a changed PID, extra target/test process, or pre/post inventory mismatch. `CORRECTED_PROC_STAT_UNAVAILABLE` owns a stable target whose corrected stat-file command lacks a valid parsed stat, including an unsuccessful command; it does not assert why the read failed. A stable valid stat and exact focus choose resumed or background. An absent target with resumed focus is drift, not an absent success. The packet must specify deterministic precedence and stop safely on any evidence that cannot satisfy one result. It may record fixed command ID, normalized exit, stdout/stderr byte counts, parsed UID/PID/state/startTicks, and content-free failure category; it must never persist stderr wording or raw output/hash.

Acceptance criteria: (1) D02 has an independently reviewed exact packet and fresh authorization before phone access; (2) admission proves current device/user/package identity and P02 lineage without Coupon exposure; (3) target absence or one stable target PID and absent test PID are proven; (4) only the corrected toybox `cat /proc/<pid>/stat` is invoked when present, with UID ownership, pre/post process maps, and normalized focus; (5) the exact five-result enum, final device/listener match, bounded containment, and privacy contract are independently verified; (6) no launch, mutation, D selector, D01 execution, or S01 replay occurs.

Acceptance tests: Offline fixed-argv test must independently assert `/proc/<pid>/stat` in the corrected `cat` vector, rejecting the old `/proc/<pid>` directory vector even if a generated command table agrees with its implementation. Test all five result branches, absent-target skip, changed PID/UID/inventory, malformed or unavailable stat, ambiguous focus, private-string leakage through every success/failure channel, output caps/timeouts, single-monitor termination, child/grandchild containment, and no-launch static audit. Runtime evidence must show one admitted device, one invocation per allowed command, final device/listener identity, no live helper, and only normalized mode-0600 records. Host tests alone do not prove current phone state.

Evidence needed: D02 packet source/command hashes, independent offline review, fresh exact authorization, normalized admission and final identity, one of the five results, per-command content-free transport outcome, guardian lifecycle, and independent runtime review. Coupon values and raw command output are unnecessary.

## Frozen S01 evidence and corrected postmortem

S01 is consumed. Its offline `preflight.json` SHA-256 is `f0948342986b47331b1c7b0b7b2a72dd3c758c9e3772a39a0d929cc3412b50a9`; `inventory.json` `f0f9ef0e844dddb4ee44d320e3cce0e7eb3b034e999b01c929476e9621e926a2`; `command-table.json` `1c334bc155f846a5346ae2e62c0fe6dcbd166a3df70a7b5d53422fed8f349b48`; `smoke_commands.py` `ca9e41e76a863132d54e97f3295520cde531d279a43db779331b530644aba526`; independent offline review `63721b81105cc431a7a551005cd8f1e74b95307e569e50f55777135802e5dfc5`. Runtime `smoke.attempt.json` SHA-256 is `e180a83b068e4688cb942be13eb41d253304cdef11cd6882421f7157a6ef224b`; `admission.json` `f1705ff8c1f0082b434774955e88046c0151a575b6cd23135a2cde167f8ad298`; `smoke.failure.json` `04fbe13881ffe070b2ae1260a9a4249a8ef6bda12f8218226635adde9cc7b858`; `guardian.lifecycle.json` `eb0e4e8eca3281177344fc6503943d65b5ed9f7cd164c55dd81253b58e708879`; independent runtime-failure review `80a6c336edd584d53f5925c9b216e1f651e1778684efbc062ff83c05029ce5f2`. These hashes identify failure evidence, not a smoke pass.

- Incident/failure: S01 lost smoke proof after its sole `MainActivity` launch. No stable PID/focus/crash or final device/listener result was sealed.
- First loss: Observation A sequence 24 used `run-as com.example.coupontracker cat /proc/{pid}`. The planned stat-file suffix was missing at the packet command-construction boundary. The transport reported `SHORT_STDERR`.
- Root cause: Frozen `smoke_commands.py` set `proc='/proc/'+str(pid)` and supplied `proc` to the `cat` tuple. It targeted the process directory, not `/proc/{pid}/stat`. The actual stderr text and any independent device condition remain unknown; no production app bug is established.
- Why previous process missed it: The command-table generator and synthetic runtime test reused the same flawed command builder, so both agreed with the wrong vector. Offline tests checked privacy and bounded transport but lacked an independently specified expected stat-file argv. Revision 1 repeated the intended `/stat` path without inspecting the frozen source.
- Prevention added: D02 uses one explicit corrected toybox stat-file command and requires an independent fixed-argv negative test that rejects the directory path. It retains normalized command exit and failure evidence without raw text.
- Remaining prevention gap: S01's nonce-anchored launch window cannot be reconstructed. D02 can prove only current state; a later smoke decision needs new Planner review, independent packet proof, and fresh exact authorization.

Decision table for later planning:

| D02 result | Permitted planning conclusion |
|---|---|
| `TARGET_ABSENT` | A new launch may be planned only with explicit authority acknowledging S01 already launched once. |
| `TARGET_PRESENT_STABLE_RESUMED` | Consider a separate no-launch current-state review; do not infer a passed S01 smoke. |
| `TARGET_PRESENT_STABLE_BACKGROUND` | Diagnose focus/lifecycle before a smoke claim; do not force-stop or relaunch automatically. |
| `TARGET_PROCESS_DRIFT` | Diagnose process lifecycle and identity before any smoke conclusion. |
| `CORRECTED_PROC_STAT_UNAVAILABLE` | Preserve normalized failure evidence and plan a different identity method; do not infer a crash or permission cause. |

## Delivery and knowledge decision

Release target: Local D02 diagnostic evidence seal only after exact offline packet review and fresh D02 device authorization.
Rollout: Commit revision 2; prepare fresh offline D02 packet; obtain independent packet `READY`; obtain fresh exact authority; run once; independently review current-state evidence; plan any later smoke separately.
Rollback or containment: Stop on first mismatch, disconnect, privacy/bounds failure, process drift, or live helper. Preserve partial evidence and mark D02 consumed. No retry, reset, cleanup, ADB restart, force-stop, or relaunch is authorized here.
Persisted spec path and revision: `docs/superpowers/specs/2026-10-30-s01-post-failure-diagnostic.md`, revision 2.
Repository and remote: Local `/Users/C/Documents/coupontracker-qwen`; remote publication is out of scope and remote identity is not asserted.
Starting branch and exact base SHA: `feature/qwen-multi-coupon-extraction` at `35dbacf13f32d9fc5a14ee6fc7b743f3930031ab`.
Working branch and target base branch: Current local branch only; no PR base selected.
Publication requested: NO. Publication authorization: NOT GRANTED.
PR title/body/draft/labels/issue: Not selected. Required CI and review policy: Local docs-only check plus independent Tester exact-commit review; no PR CI is selected.
Merge method and eligibility: Not selected. Merge authorization: NOT REQUESTED.
Post-merge verification: Not applicable. Branch cleanup: PRESERVE.
Open questions: Current target process/focus and whether the corrected stat file remains readable now. The earlier stderr text cannot be recovered from S01 evidence.
Bounded assumptions: P02 preservation and R03 log-format proof are prior seals; D02 must verify their lineage and current device identity again.
Materially missing intake: None for this planning revision. D02 phone action remains blocked pending exact packet review and fresh authority.

Knowledge-base decision: No separate KB edit for this docs-only correction. This persisted revision records the source-level first loss, why the prior tests missed it, prevention, and remaining gap. MCP status: failed — codebase-memory-mcp did not have an indexed project in this campaign, so accepted frozen source and immutable runtime evidence supply the proof.

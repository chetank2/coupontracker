# S01 post-failure command diagnostic

Identity: `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-STATE-D01-20261030-R01`
Revision: 1
Date: 2026-10-30
Owner: CouponTracker device-verification workflow
Risk class: HIGH — a real-coupon app was launched once, its current process state is unknown, and a poorly scoped diagnostic could expose private data or repeat a consumed action.

## Product Intake and decision

Product Intake provenance: The user's request to continue the retained-coupon verification, revision-4 D04 recovery specification at commit `e6f513eabae1106ed97fd9214632fd68f07634d0`, the independently reviewed S01 offline packet, and its independently sealed one-shot runtime failure. The accepted Planner D01 packet narrows the next action to a fresh read-only state diagnostic. This specification records intent; it does not authorize a phone command.

User problem: S01 completed its exact admission and sole `MainActivity` launch, then lost smoke proof at observation A's `/proc` stat command, sequence 24. The S01 transport reported only `SHORT_STDERR`. It discarded the command exit and normalized stderr cause, so the current app state and cause of that command failure remain unknown.

User-visible outcome: Obtain a privacy-safe, current-state classification that shows whether the target process is absent or present, whether its `/proc` stat is readable through the original and absolute executable forms, and whether `MainActivity` is resumed. The result guides a later, separately authorized smoke decision; it does not repair or complete S01.

Primary user/workflow: User 0 on the already admitted `ZD2226NNY9` moto g82 5G (API 33), with seven retained Coupon rows preserved by P02. The device owner wants to know the app's current state without a second launch or coupon interaction.

Severity or business value: A failed command-contract proof blocks the smoke result. A narrow diagnostic can distinguish an absent process, command-path discrepancy, permission denial, process drift, or an unclassified failure before any follow-up is planned.

User story: As the device owner, I want the failed observation classified from current read-only evidence so that the next smoke plan can account for the already consumed launch without risking retained coupons.

In scope: Prepare a separately reviewed, one-shot D01 packet. After its own independent `READY` and fresh exact D01 authorization, admit the same device and user 0 with normalized identity checks; read the current target and test process state; compare the original and absolute `/proc` stat command forms only when the target is present; record normalized exits, byte counts, stderr categories, parsed PID/state/startTicks when available, resumed-activity state, and final device/listener identity. The target may be absent or have exactly one PID. User 10 is checked only through global user listing and must remain disabled and untouched.

Non-goals: No app launch or relaunch, logcat collector, force-stop, navigation, screenshot, coupon contents, coupon access, import, edit, save, install or reinstall, user-10-targeted command, D recovery selector, automatic-save opening, production extraction E2E, reset, cleanup, or retry. D01 does not reconstruct S01's launch window or certify the earlier smoke attempt.

Impacted surfaces: Host-side bounded ADB command packet and normalized evidence only. No Android source, Room data, app UI, model, or production behavior changes.

UX states: If the target is absent, record `TARGET_ABSENT` and the read-only focus result; skip all target `/proc` probes. If present, record one of the exact diagnostic result enums below. Any admission drift, unexpected test process, malformed or overflowing output, or failed containment stops the packet without a product UI change.

Data or architecture impact: None on app data. The diagnostic reads only fixed process and activity metadata. Raw package, process, `/proc`, dumpsys, stdout, and stderr text remains transient in bounded memory; no raw text or raw transport hash is persisted or printed.

## Required diagnostic contract

The D01 packet must use a fresh root, `/private/tmp/ct-e891-d04-post-s06-retained-coupon-smoke-state-d01-20261030-r01`, and a fixed 60-second campaign deadline. It must independently pin P02 preservation, R03 main-buffer format, S01 offline review, and S01 runtime failure evidence by SHA-256. It must reuse the reviewed normalized admission rules, with target PID either absent or exactly one, test PID absent, user 0 current/unlocked/awake, user 10 present/disabled/parented to user 0, and installed package identity unchanged. An existing ADB listener is required; no start-server command is permitted.

When the target is present, run exactly one invocation of each in this order, using the admitted serial and observed PID: target `pidof`; test `pidof`; `ps -A -o PID,NAME` before probes; `run-as com.example.coupontracker id -u`; `run-as com.example.coupontracker /system/bin/toybox stat -c %u /proc/{pid}`; original `run-as com.example.coupontracker cat /proc/{pid}/stat`; absolute `run-as com.example.coupontracker /system/bin/toybox cat /proc/{pid}/stat`; `ps -A -o PID,NAME` after probes; and package-scoped `dumpsys activity activities com.example.coupontracker`. The pre/post process maps must both be exactly `{pid: com.example.coupontracker}` with no child or test process. If the target is absent, run only the focus query after target/test PID checks. Finish with exact device listing and existing-listener checks matching admission.

The packet must retain a content-free per-command record: fixed command ID, exit classification, stdout/stderr byte counts, one stderr category, and parsed PID/state/startTicks only when grammar succeeds. The stderr categories are exactly `EMPTY`, `PERMISSION_DENIED`, `NO_SUCH_PATH_OR_PROCESS`, `EXEC_FAILED`, `RUN_AS_REJECTED`, `TRANSPORT_FAILURE`, and `UNKNOWN_NONEMPTY`. A category is evidence about a command result, not a claim about the app's root cause. The diagnostic result enum is exactly:

- `TARGET_ABSENT`
- `TARGET_PRESENT_BOTH_READABLE`
- `TARGET_PRESENT_ABSOLUTE_ONLY`
- `TARGET_PRESENT_ORIGINAL_ONLY`
- `TARGET_PRESENT_BOTH_PERMISSION_DENIED`
- `TARGET_PRESENT_BOTH_MISSING`
- `TARGET_PRESENT_RUN_AS_REJECTED`
- `TARGET_PROCESS_DRIFT`
- `TARGET_PRESENT_UNCLASSIFIED_FAILURE`

The D01 packet must define deterministic priority among these outcomes, reject mixed or ambiguous evidence as `TARGET_PRESENT_UNCLASSIFIED_FAILURE`, preserve the original command exit as a normalized field, and stop on the first identity, privacy, bounds, or lifecycle mismatch. Its client and independent guardian must bound every short command and prove no live child after each command and at completion. A failed or disconnected D01 attempt is consumed; no command is retried. Independent Tester review seals the result.

Acceptance criteria: (1) D01 has an independently reviewed exact packet and fresh authorization before phone access; (2) admission proves device, user, installed package, and P02 lineage without exposing Coupon values; (3) the target is classified as absent or exactly one stable process, with test process absent; (4) both `/proc` command forms are compared only when present, with normalized exit/stderr categories and parsed stat fields; (5) focus and final device/listener identity are recorded without launch; (6) no raw private output or hash, app mutation, user-10 targeting, or replay of S01/D occurs; (7) independent Tester verifies the exact D01 evidence.

Acceptance tests: Offline exact-argv and enum/taxonomy tests; parser negatives for missing, denied, rejected, malformed, ambiguous, and process-drift results; synthetic private-string checks across success and error channels; output cap/timeout, guardian/client death, child and grandchild containment, absent-target skip, and no-launch static audit. Runtime proof must show one admitted device, matching final identity, one invocation per command, no live helper process, and only normalized mode-0600 evidence. Source or host tests alone cannot establish phone state.

Evidence/analytics needed: D01 identity, independent packet review, fresh authorization record, exact source/command hashes, normalized admission and final identity, process/focus classification, per-command exit/byte-count/category, containment lifecycle, and independent runtime review. Coupon values and raw command text are unnecessary.

## S01 evidence and postmortem

S01 is consumed. Its offline `preflight.json` SHA-256 is `f0948342986b47331b1c7b0b7b2a72dd3c758c9e3772a39a0d929cc3412b50a9`; `inventory.json` `f0f9ef0e844dddb4ee44d320e3cce0e7eb3b034e999b01c929476e9621e926a2`; `command-table.json` `1c334bc155f846a5346ae2e62c0fe6dcbd166a3df70a7b5d53422fed8f349b48`; independent offline review `63721b81105cc431a7a551005cd8f1e74b95307e569e50f55777135802e5dfc5`. Runtime `smoke.attempt.json` SHA-256 is `e180a83b068e4688cb942be13eb41d253304cdef11cd6882421f7157a6ef224b`; `admission.json` `f1705ff8c1f0082b434774955e88046c0151a575b6cd23135a2cde167f8ad298`; `smoke.failure.json` `04fbe13881ffe070b2ae1260a9a4249a8ef6bda12f8218226635adde9cc7b858`; `guardian.lifecycle.json` `eb0e4e8eca3281177344fc6503943d65b5ed9f7cd164c55dd81253b58e708879`; independent runtime-failure review `80a6c336edd584d53f5925c9b216e1f651e1778684efbc062ff83c05029ce5f2`. These are evidence identities, not a passed smoke result.

- Incident/failure: S01 lost smoke proof after its sole `MainActivity` launch; the final stable PID/focus/crash and final device/listener checks did not complete.
- First loss: Observation A's original `run-as ... cat /proc/{pid}/stat` command, sequence 24, returned packet code `SHORT_STDERR`. Its command exit and normalized stderr cause were not retained.
- Root cause: Packet transport evidence was too coarse to classify that command. The underlying command failure and current app state are unknown; no production app defect is established.
- Why previous process missed it: Offline privacy tests correctly prohibited raw command output but did not require a normalized exit and stderr taxonomy on the failure path.
- Prevention added: D01 requires content-free exit, byte-count, and stderr-category evidence for both original and absolute `/proc` probes, plus current process/focus and final identity checks. It cannot relaunch automatically.
- Remaining prevention gap: D01 cannot reconstruct S01's nonce-anchored launch window. The app may now be absent, running, or changed; a later smoke strategy needs new Planner review, independent packet proof, and fresh exact authorization.

Decision table for later planning:

| D01 result | Permitted planning conclusion |
|---|---|
| `TARGET_ABSENT` | A new launch may be planned only with explicit authority acknowledging S01 already launched once. |
| Present with stable process | Do not force-stop or relaunch automatically; plan a no-launch current-state check or a separately authorized launch. |
| `TARGET_PRESENT_ABSOLUTE_ONLY` | A later proof may use the absolute toybox command after independent contract review. |
| Both probes denied | Plan a non-`/proc` identity method; do not infer a target crash. |
| `TARGET_PROCESS_DRIFT` | Diagnose lifecycle before any smoke conclusion. |
| Unclassified or mixed failure | Preserve the evidence, stop, and replan; no retry within D01. |

## Delivery and knowledge decision

Release target: Local D01 diagnostic evidence seal only, after an independently reviewed packet and fresh exact D01 device authorization.
Rollout: Commit this specification; prepare the offline D01 packet; obtain independent packet `READY`; obtain fresh exact authorization; run once; independently review runtime evidence; plan any later smoke separately.
Rollback or containment: Stop on first mismatch, disconnect, privacy or bounds failure, unexpected app state, or live helper process. Preserve partial evidence and mark D01 consumed. No retry, reset, cleanup, force-stop, ADB restart, or relaunch is authorized here.
Persisted spec path and revision: `docs/superpowers/specs/2026-10-30-s01-post-failure-diagnostic.md`, revision 1.
Repository and remote: Local `/Users/C/Documents/coupontracker-qwen`; remote publication is outside this packet and no remote identity is asserted.
Starting branch and exact base SHA: `feature/qwen-multi-coupon-extraction` at `e6f513eabae1106ed97fd9214632fd68f07634d0`.
Working branch and target base branch: Current local branch only; no PR base selected.
Publication requested: NO. Publication authorization: NOT GRANTED.
PR title/body/draft/labels/issue: Not selected. Required CI and review policy: Not applicable to this local docs-only commit; independent Tester must verify the exact commit.
Merge method and eligibility: Not selected. Merge authorization: NOT REQUESTED.
Post-merge verification: Not applicable. Branch cleanup: PRESERVE.
Open questions: Current target process/focus, exact exit and stderr category of the original and absolute `/proc` probes, and whether an eventual new smoke launch is needed.
Bounded assumptions: P02's seven-row preservation and R03's main-buffer format seal are prior evidence; D01 must verify lineage and current identity again.
Materially missing intake: None for this planning document. D01 device action remains blocked pending exact packet review and fresh authority.

Knowledge-base decision: No separate KB edit for this docs-only task. This persisted specification records the S01 failure lesson, first loss, prevention, and remaining gap. MCP status: failed — codebase-memory-mcp did not have an indexed project in this campaign, so this document uses accepted source and immutable runtime evidence rather than graph claims.

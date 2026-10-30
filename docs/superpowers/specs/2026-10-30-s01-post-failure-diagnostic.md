# S01 post-failure topology diagnostic

Identity: `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-TOPOLOGY-D03-20261030-R01`
Revision: 3 (D02 topology result corrected; D03 planning only)
Date: 2026-10-30
Owner: CouponTracker device-verification workflow
Risk class: HIGH — S01 launched the real-coupon app once, its current process state may include declared auxiliary processes, and a follow-up must protect private data and one-shot boundaries.

## Product Intake and decision

Product Intake provenance: The user's request to continue retained-coupon verification; revision-4 D04 recovery spec at `e6f513eabae1106ed97fd9214632fd68f07634d0`; frozen S01 packet and runtime-failure evidence; revision-2 corrected proc-stat spec at `b7ad6762a2a7bb7d3eab147c89af22690630d62e`; the independently reviewed D02 no-launch packet and its runtime result; and the accepted Planner D03 topology correction. This document persists intent. It authorizes no phone command.

User problem: D02 reported `TARGET_PROCESS_DRIFT` because both process-inventory parses failed a sole-main equality predicate. D02 stored only `{"match": false}` for each map, so the actual offending row is unrecoverable. The pinned installed target APK declares `:gemma` and `:ocr` processes. D02's label therefore overstates what its evidence proves: a valid declared role, an undeclared role, malformed input, and temporal drift cannot be distinguished.

User-visible outcome: A fresh no-launch D03 diagnosis classifies whether the app is absent, main-only, or running an APK-declared process topology, and whether `MainActivity` is resumed or background, across two observations at least five seconds apart. It assigns explicit failure categories to topology change, undeclared target process, test-process presence, unreadable process grammar, unavailable proc identity, and changing or ambiguous focus. It does not certify S01 smoke or reconstruct D02's discarded rows.

Primary user/workflow: User 0 on serial `ZD2226NNY9`, moto g82 5G, API 33, with P02's seven retained Coupon rows. The device owner needs current process and focus evidence without a second launch or coupon interaction.

Severity or business value: A false or ambiguous drift label blocks an evidence-backed smoke decision. A bounded role-aware diagnostic prevents an unsupported relaunch or an unsupported crash claim.

User story: As the device owner, I want current target processes checked against the installed APK's declared roles at two times so that later smoke planning reflects actual process topology without touching coupons.

In scope: Define a separately reviewed, one-shot D03 offline packet. After independent exact-packet `READY` and fresh exact D03 authorization, admit the same device, user 0, installed package identities and P02 lineage; inspect target/test process topology and corrected proc identity twice at least five seconds apart; classify focus; prove final device/listener identity; and persist only normalized privacy-safe evidence. The allowed target role names come from the pinned installed APK: `MAIN` (`com.example.coupontracker`), `DECLARED_GEMMA` (`com.example.coupontracker:gemma`), and `DECLARED_OCR` (`com.example.coupontracker:ocr`).

Non-goals: No launch or relaunch, logcat, marker, force-stop, navigation, screenshot, coupon contents or access, import, edit, save, install or reinstall, user-10-targeted command, D recovery selector, automatic-save opening, production extraction E2E, reset, cleanup, or retry. D03 cannot reconstruct S01's nonce-anchored launch window or the raw D02 process maps.

Impacted surfaces: Future host-side bounded ADB diagnostic packet and normalized evidence only. No Android source, Room data, app UI, model, or production behavior change.

UX states: Report one exact D03 result below; no product UI action. An absent main process is a success only when all allowed target roles are absent and focus is background at both observations. A stable main-only or declared-role topology is a success with stable resumed or background focus. Any undeclared or test process, changed topology, unreadable grammar, unavailable identity, or changing/ambiguous focus is a failure category, not an inferred crash.

Data or architecture impact: None on app data. Raw process rows, package/dumpsys/proc bytes, stdout/stderr text, and their hashes remain transient in bounded memory. Persist only normalized role labels, numeric PID/UID/startTicks where permitted, focus state, counts, fixed command outcomes, and final identity. User 10 is checked only through global listing and remains disabled and untouched.

## Frozen evidence and interpretation boundary

The installed R03 target base APK SHA-256 is `18e3e819cff88e3e815c9a2424c7b53fe2a087d5100bb7502df5972721af44c3`. The host tool `/Users/C/Library/Android/sdk/build-tools/37.0.0/aapt` SHA-256 is `286a375a9e02067bc93c638eddb8909659925dd7d52ddcb1e98eee0f08b70df3`; its read-only manifest inspection shows declarations for `:gemma` and `:ocr`. The host `aapt dump xmltree` output is a source-inspection aid, not a runtime evidence artifact or raw process-map substitute.

D02's independently reviewed runtime result is `state.result.json` SHA-256 `f793fb881f92d382212bc6f9037e898b5f318c8410a8e7ab9b93667cdff941af`, with independent runtime review SHA-256 `992f0d6ac99640567bd1151c9c75b16b5acf4b9cf64598c891eae845d9f48bb6`. It records result `TARGET_PROCESS_DRIFT`, both `ps_pre` and `ps_post` as `{"match": false}`, corrected `/proc/<pid>/stat` command exit 0, and background focus. It does not retain the offending process row or prove a PID restart. S01 remains consumed after its sole launch; its independent runtime-failure review SHA-256 is `80a6c336edd584d53f5925c9b216e1f651e1778684efbc062ff83c05029ce5f2`. P02's preservation seal SHA-256 is `aa81f8fd1e48050b86ddaf395f5b24f3c6bf22cf81e3610b8451a04ec9dab642`, reporting seven Coupon rows and digest `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`.

D01 remains `RETIRED_UNEXECUTED_INCORRECT_ROOT_CAUSE`; revision 2 correctly identified S01's wrong `cat /proc/{pid}` directory argv and planned D02. D02 is consumed and cannot be retried. Its topology label must be read as a failed sole-main predicate, not a proven temporal drift or an exact list of running processes.

## Required D03 packet and result contract

Fresh identity: `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-TOPOLOGY-D03-20261030-R01`. Fresh root: `/private/tmp/ct-e891-d04-post-s06-retained-coupon-smoke-topology-d03-20261030-r01`. The packet must pin the revision-3 spec, R03 APK and declared-role proof, P02 seal, S01 failure review, D02 result and independent review, and its own exact source/command manifest. A 60-second hard deadline covers admission, both observations, five-second separation, final checks, and containment. Every command runs once in its specified place, with D02's bounded transport caps and a single independent guardian monitoring one gated short-command PGID at a time. No ADB start-server.

Admission order: H0 existing ADB listener and exact device listing, then D02-equivalent normalized admission of exactly serial `ZD2226NNY9`, model moto g82 5G, API 33, current unlocked/awake user 0, global user list proving user 10 present/disabled/parented to user 0 with no extra users, and unchanged installed target/test package identities. No user-10-targeted command.

Observation A then B use the same exact read-only order: target `pidof`, test `pidof`, `ps -A -o PID,NAME`; if a main PID exists, `run-as com.example.coupontracker id -u`, `run-as com.example.coupontracker /system/bin/toybox stat -c %u /proc/<pid>`, and corrected `run-as com.example.coupontracker /system/bin/toybox cat /proc/<pid>/stat`; then package-scoped `dumpsys activity activities com.example.coupontracker`. Each device command uses `/Users/C/Library/Android/sdk/platform-tools/adb -s ZD2226NNY9 shell -T -n`. The host monotonic interval between completed observations is at least five seconds. The packet must parse all target-owned process rows into exact APK-declared role labels or reject them, reject any test process, require unique PID per role, compare complete normalized role-to-PID maps between observations, and require equal positive UID plus matching proc PID/state/startTicks for the main process when present. Auxiliary roles are identified by exact role name and PID; this packet does not claim their UID or startTicks. An auxiliary role without main is `TARGET_TOPOLOGY_CHANGED`. It must normalize focus at each observation without persisting raw dumpsys text. Finish with exact device listing and listener matching admission, guardian lifecycle, and absence of live host children.

The D03 result enum is exactly:

- Success: `TARGET_ABSENT_STABLE_BACKGROUND`, `TARGET_MAIN_ONLY_STABLE_BACKGROUND`, `TARGET_MAIN_ONLY_STABLE_RESUMED`, `TARGET_DECLARED_TOPOLOGY_STABLE_BACKGROUND`, `TARGET_DECLARED_TOPOLOGY_STABLE_RESUMED`.
- Failure: `TARGET_TOPOLOGY_CHANGED`, `UNDECLARED_TARGET_PROCESS`, `TEST_PROCESS_PRESENT`, `PROCESS_GRAMMAR_UNREADABLE`, `PROC_IDENTITY_UNAVAILABLE`, `FOCUS_CHANGED_OR_AMBIGUOUS`.

The packet must define deterministic precedence so an unreadable row is not silently treated as a missing role, an undeclared target process is not called temporal drift, and a changed allowed role map is not called stable. A failure result may be sealed when admission/final identity and containment remain intact; a transport, privacy, timeout, disconnect, or identity failure stops with fixed content-free code. Neither a failure category nor a success category proves the historical D02 offending row. A failed D03 attempt is consumed and cannot be retried.

Acceptance criteria: (1) D03 exact offline packet is independently `READY` and has fresh exact authorization before any phone command; (2) pinned installed APK declarations and current package identity are verified; (3) admission and final device/listener identity match with user 10 disabled and untouched; (4) both observations are complete at least five seconds apart and use only the reviewed fixed commands; (5) exact declared-role parser and all eleven result categories are independently tested, including malformed/undeclared/test rows and map changes; (6) raw process maps and private output never persist or hash; (7) no launch, mutation, D01/D02 replay, or S01 replay occurs; (8) independent Tester seals the exact runtime result.

Acceptance tests: Offline fixed-argv and installed-APK declaration checks; role-map grammar and exact-name tests; synthetic main-only, declared `:gemma`/`:ocr`, absent, background/resumed, topology-change, undeclared, test-process, unreadable, unavailable-proc, and focus-change cases; private-string leakage tests across success/failure; output caps, timeout, lease/control failure, SIGTERM/SIGKILL, child/grandchild containment, five-second spacing, absent skip, and no-launch static audit. Device proof must show one admitted serial, exact package lineage, normalized role and focus observations, final identity, no live helper, and only mode-0600 evidence. Source or host tests alone cannot establish current phone state.

Evidence needed: D03 source/command hashes, independent offline review, fresh exact authorization, normalized admission/final identity, two role/focus observations and timing, one result, per-command content-free outcome, guardian lifecycle, and independent runtime review. Coupon values, raw process rows, and raw command-output hashes are unnecessary.

## D02 topology postmortem and future decision

- Incident/failure: D02 sealed `TARGET_PROCESS_DRIFT` after both process-inventory parses failed; its result was too broad to support a current-state conclusion.
- First loss: The packet applied a sole-main equality predicate at the process-topology boundary. Both failures were then collapsed to `{"match": false}` without a normalized role map or reason.
- Root cause: The predicate excluded valid APK-declared `:gemma` and `:ocr` roles. The actual historical offending D02 row remains unknown, so a declared auxiliary process is a plausible explanation, not a proven one.
- Why previous process missed it: Synthetic D02 cases assumed a sole main process, and privacy-safe storage discarded the raw maps without retaining normalized role/rejection evidence.
- Prevention added: D03 pins an APK-derived role allowlist, captures two normalized complete role maps, and distinguishes allowed topology, undeclared row, grammar failure, test process, unavailable proc identity, focus uncertainty, and temporal topology change.
- Remaining prevention gap: D03 cannot recover D02's discarded row or S01's launch window. A later smoke plan requires new Planner review, independent packet proof, and fresh exact authorization.

| D03 result | Later planning decision |
|---|---|
| `TARGET_ABSENT_STABLE_BACKGROUND` | A new S02 launch may be planned only with explicit authority acknowledging S01 already launched. |
| Stable background success | A new S02 launch may be planned only with the same explicit acknowledgement and fresh scope. |
| Stable resumed success | Ask the user to choose a separate no-launch stability review or a newly authorized launch; do not infer S01 passed. |
| Any changed, unknown, test, unreadable, unavailable, or ambiguous failure | No launch; diagnose or replan from the sealed D03 evidence. |

## Delivery and knowledge decision

Release target: Local D03 topology diagnostic evidence seal only after exact offline packet review and fresh D03 device authorization.
Rollout: Commit revision 3; prepare fresh offline D03 packet; obtain independent packet `READY`; obtain fresh exact authority; run once; independently review current-state evidence; decide any later smoke separately.
Rollback or containment: Stop on identity drift, disconnect, privacy/bounds failure, unsupported topology, or live helper. Preserve partial evidence and mark D03 consumed. No retry, reset, cleanup, ADB restart, force-stop, or relaunch is authorized here.
Persisted spec path and revision: `docs/superpowers/specs/2026-10-30-s01-post-failure-diagnostic.md`, revision 3.
Repository and remote: Local `/Users/C/Documents/coupontracker-qwen`; remote publication is out of scope and remote identity is not asserted.
Starting branch and exact base SHA: `feature/qwen-multi-coupon-extraction` at `b7ad6762a2a7bb7d3eab147c89af22690630d62e`.
Working branch and target base branch: Current local branch only; no PR base selected.
Publication requested: NO. Publication authorization: NOT GRANTED.
PR title/body/draft/labels/issue: Not selected. Required CI and review policy: Local docs-only check plus independent Tester exact-commit review; no PR CI is selected.
Merge method and eligibility: Not selected. Merge authorization: NOT AUTHORIZED.
Post-merge verification: Not applicable. Branch cleanup: PRESERVE.
Open questions: Current process topology/focus and the exact D02 offending row, which cannot be recovered from retained evidence.
Bounded assumptions: P02 preservation, R03 APK identity, and S01/D02 reviews are prior seals; D03 must verify lineage and current device identity again.
Materially missing intake: None for this planning revision. D03 phone action remains blocked pending exact packet review and fresh authority.

Knowledge-base decision: No separate KB edit for this docs-only correction. This persisted revision records the first loss, rejected inferences, prevention, and remaining gap. MCP status: failed — codebase-memory-mcp did not have an indexed project in this campaign; frozen source and immutable runtime evidence supply the targeted proof.

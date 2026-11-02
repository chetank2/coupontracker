# S01 follow-up retained-coupon smoke

Identity: `CT-E891-D04-POST-S02-R02-PRESERVE-P03-20261102-R01`
Revision: 6 (post-R02 coupon preservation before any cold-only smoke)
Date: 2026-11-02
Owner: CouponTracker device-verification workflow
Risk class: HIGH — the installed app holds retained real coupons and R02 launched it without a postlaunch Coupon comparison.

## Revision-6 Product Intake and decision

Product Intake provenance: The user's request to continue D04 retained-coupon verification; P02's privacy-safe seven-row oracle; the consumed S02 R02 launch failure; S03's independently reviewed absent-target no-launch result; and the accepted Planner P03 preservation packet. This spec persists the next gate. It does not authorize a phone command or a future smoke launch.

User problem: S02 R02 launched the retained-coupon app but stopped before postlaunch proof. S03 later observed the target absent, with no app launch, collector, marker, or Coupon query. P02's seven-row digest therefore remains prior preservation evidence only; the Coupon state after R02 is UNKNOWN.

User-visible outcome: Obtain one fresh privacy-safe C1 count/hash comparison against the P02 seven-row oracle. Report `POST_R02_COUPON_PRESERVATION_MATCH` only if the exact table grammar, count, digest, JUnit semantics, immutable build identity, absent target/test processes, and final device/listener checks all pass. Report `POST_R02_COUPON_PRESERVATION_MISMATCH` for an observed Coupon count/hash difference; any other admission, C1, privacy, timeout, or containment failure is a distinct failure and never a match. No Coupon value is displayed or changed.

Primary user/workflow: Device owner on user 0 of serial `ZD2226NNY9`, moto g82 5G API 33. User 10 remains disabled and untouched. The target/test APKs already installed on the phone must be freshly admitted; neither is reinstalled by this gate.

Severity or business value: A second real-coupon smoke launch would rely on stale preservation evidence. P03 closes the missing post-R02 Coupon state gate before a conditional future cold-only S04 can even be prepared.

User story: As the device owner, I want to know whether my seven retained coupons remained unchanged after R02's launch before anyone plans another app launch.

In scope: Fresh P03 offline preparation and independent review; fresh exact P03 authorization; one read-only four-stage LISTENER, ADMISSION, C1-BASELINE, FINAL workflow; one frozen C1 run using S08's 21-key after-capture manifest; exact count/hash comparison; absent target/test PIDs before and after C1; final device/listener and helper containment; independent result review. The packet must mechanically derive the C1 command and manifest from accepted P02 source/evidence rather than invent argv.

Non-goals: No S04 preparation or phone action before a P03 MATCH and separate Planner review; no app launch, navigation, force-stop, install, reboot, ADB restart, D selector, coupon content read, edit, save, import, automatic-save opening, user-10-targeted command, or production import/extraction/save E2E. P03 does not repair or replay S02 or S03.

Acceptance criteria: (1) Fresh P03 offline packet independently READY and fresh exact device authority; (2) pinned P02/S08/S03/R02 lineage and strict current listener/device/user0/unlocked-awake/user10-disabled/APK identity admission; (3) target/test PIDs absent before and after the sole C1 invocation; (4) exact S08 after-capture manifest, both automatic-save flags false, frozen C1 driver/immutable build identity, bounded 180-second/4-MiB stdout/64-KiB stderr/8-KiB line and process-group containment; (5) instrumentation and JUnit semantic PASS and exactly one full-match `C1-BASELINE TABLE db=app table=coupons rows=7 sha256=dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`; (6) final device/listener match and no live helper; (7) only count/hash and normalized private mode-0600 evidence, independent runtime seal. Stop on first mismatch or failure, consume the P03 identity, and never retry.

Risk class: HIGH. Release target: Local P03 Coupon-preservation evidence seal only. Rollback or containment: Preserve first-failure and lifecycle evidence; do not change Coupon data, reset, clean, retry, or advance to S04. A new action requires a fresh reviewed packet and authority.

## Frozen S03/R02 evidence and P03 boundary

P03 identity is `CT-E891-D04-POST-S02-R02-PRESERVE-P03-20261102-R01`; root `/private/tmp/ct-e891-d04-post-s02-r02-preserve-p03-20261102-r01`. S03 independent runtime review SHA-256 is `b6c889e5444b8431f00954ab608f72fa2a6c5826a0d2a25064fa4b6bd96a626f`; its result SHA-256 is `0027980cd21b521efb5aff6dd6985f07af83e6ef4b7c1c5dc635202808c417d3`, exact result `CURRENT_TARGET_ABSENT_NO_LAUNCH`. The target and test pidof commands returned absent at S03 setup, package-scoped focus did not show resumed MainActivity, and final device/listener and host containment passed. S03 ran no collector, marker, C1, or launch. Target absence was proven at that setup observation only; it does not prove continued absence or why the process exited.

S02 R02 independent failure review SHA-256 is `7a84a8ccdcc28e6cdb25f680546a73c58b981cab9f53e93185b08e3bb6d1c63a`. R02 admitted exact device and installed APK bytes, then invoked one launcher activity. The blanket launch-output token parser returned `LAUNCH_ERROR`; it did not retain the exact line, launch state, postlaunch focus/PID, END marker, or a postlaunch Coupon baseline. R02 was consumed. The prior P02 oracle has exactly seven rows with SHA-256 `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`; this is the comparison target, not current Coupon proof.

The S08 host seal SHA-256 is `584bb216bec0e432b9d5dcdf56e2f382320607ede0150cb4237318b20dd36d4d`; its `after-capture.json` SHA-256 is `af3234730f79283a53ce2e976ec222e94ea3d80fb1501ef99bf33e0cbb9abd11`; frozen C1 driver SHA-256 is `5b0857f396ea0c84135373a78d088724bd06b1f4218d5e95d0cc32d1792d6339`. P02's accepted packet holds the exact read-only C1 command and bounded helper contract. P03 must derive and pin those bytes and prove the S08 21-key manifest, both auto-save flags false, and immutable build identity. It may not reconstruct missing fields from hashes or prior prose.

P03's stages are exactly LISTENER, ADMISSION, C1-BASELINE, FINAL. LISTENER proves an existing ADB listener without starting one. ADMISSION requires exact one authorized device, user0 unlocked/awake, global user10 disabled-parent0/no extra users, installed package/build identity, and target/test PIDs absent. C1-BASELINE writes a one-shot attempt marker before its first listener/PID read and invokes the frozen read-only instrumentation once with the S08 manifest and both auto-save flags false, bounded as above. It requires one and only one exact table line for `db=app table=coupons` with seven rows and the P02 digest, plus semantic JUnit PASS and required database/completion markers; no Coupon values or raw rows may persist. FINAL rechecks target/test PID absence and exact device/listener, with helper process groups absent. Only a sealed `POST_R02_COUPON_PRESERVATION_MATCH` permits Planner to consider a new cold-only S04 packet; a match does not itself authorize or prepare S04.

## Revision-6 postmortem and future decision

- Incident/failure: R02 consumed one launch and failed its parser before postlaunch/final proof; S03 later found the target absent and made no Coupon query.
- First loss: The device-verification sequence lacked a post-R02 C1 preservation gate before considering another retained-coupon launch.
- Root cause: The prior P02 baseline and S03 absent-target diagnosis were distinct gates; neither measured Coupon state after R02. R02's parser failure left no postlaunch Coupon comparison.
- Why previous process missed it: The R02 smoke packet focused on app PID/focus/crash proof and stopped at its first parser failure; S03 was intentionally scoped to current target state. Treating the older P02 digest as current would overstate preservation.
- Prevention added: P03 requires one fresh, read-only, bounded C1 count/hash baseline compared to the seven-row P02 oracle, with false automatic-save flags, absent target/test PIDs, and independent evidence review before any S04 planning.
- Remaining prevention gap: Until P03 runs and is independently sealed, post-R02 Coupon integrity is UNKNOWN. Even a match does not prove D recovery or production E2E, and a later S04 cold launch needs its own plan, independent review, and fresh authority.

Decision: P03 MATCH may open a Planner decision on a cold-only S04 successor because S03 found the target absent at its observation. P03 MISMATCH or any uncertain/failed proof blocks S04. A later admission must still establish current target absence; S03's historical absence is not a standing launch condition. S04 preparation is deferred until a P03 MATCH seal, not included in this work.

## Revision-6 delivery and knowledge record

Persisted path/revision: `docs/superpowers/specs/2026-10-30-s01-post-failure-diagnostic.md`, revision 6. Starting branch/base: `feature/qwen-multi-coupon-extraction` at `4cc979f52ce1e22132c824c5119dea450a751121`; verify at commit. Scope is this file only. Local docs commit and independent exact-commit Tester review are the delivery target. Publication: NO; publication authority: NOT GRANTED; PR/base/CI: not selected; merge: NOT AUTHORIZED; cleanup: PRESERVE. No device authority follows from this docs commit. Open questions: post-R02 count/hash, current target/test absence at P03 admission, and later S04 current-state conditions. Bounded assumption: P02/S08 and R02/S03 seals supply immutable lineage, not current Coupon state. Knowledge-base decision: no separate KB edit for this docs-only revision; this spec records failure, first loss, cause, missed proof, prevention, and remaining gap. MCP status: unconfigured for this documentation/evidence slice; targeted committed spec and sealed runtime evidence were read directly.

## Historical revision-5 and revision-4 record (superseded for future action)

The sections below preserve earlier intent and evidence. Their S03 no-launch result boundary, S02 conditional launch plans, and prior P02 preservation statements are historical. Revision 6 above is the sole current P03 action boundary and does not authorize S04 preparation or a phone command.

## Revision-5 Product Intake and decision

Product Intake provenance: The user's request to continue retained-coupon verification; P02 seven-coupon preservation; R03 main-buffer format seal; S01, D02, and D03 consumed diagnostics; committed revision-4 S02 product intent at `291153306c91cc759c19558428af24fac259cb28`; and the independently reviewed S02 R02 one-shot failure. Planner accepted a fresh S03 no-launch packet. This document persists intent and does not authorize a phone command.

User problem: S02 R02 invoked its sole fixed MainActivity launch after admission and both installed APK byte checks passed. Its structured launch fields passed, but a blanket search for Error, Warning, Exception, or Security matched an unretained output line and stopped at `LAUNCH_ERROR`. The exact line and launch state were discarded. No postlaunch PID/focus observation, END marker, final device/listener proof, or post-R02 coupon integrity comparison occurred. The app's present state and a crash-free bounded window remain unknown.

User-visible outcome: After a fresh, independently reviewed S03 packet and exact S03 authorization, report the current target main-process and MainActivity state without another launch. If target is present, observe its PID/UID/startTicks and focus twice at least five host-monotonic seconds apart inside nonce-anchored main-buffer crash monitoring. If absent, report absence and background focus after final identity checks. These are current-state results, not a retrospective S02 launch pass.

Primary user/workflow: Device owner on user 0, serial `ZD2226NNY9`, moto g82 5G API 33, with seven retained Coupon rows last proven by P02. User 10 remains disabled and untouched.

Severity or business value: The R02 packet lost smoke proof after a real launch; current state must be established before deciding any further launch. A no-launch S03 window gives bounded evidence without repeating the consumed S02 action.

User story: As the device owner, I want to know whether the previously launched app is now present, stable, resumed or background, and free of a fresh target crash during a bounded observation, without another app launch or coupon access.

In scope: Fresh S03 offline packet, independent review and exact authorization; existing-listener and exact-device admission; target and test installed base-APK byte identity by bounded hash-only streams; current target/test PID and package-scoped focus; for a present target, run-as UID, toybox owner UID, corrected toybox `/proc/<pid>/stat`, two observations at least five seconds apart, nonce-anchored main-buffer target-crash check, final device/listener and host containment; independent result review. The absent branch checks focus is not the target MainActivity resumed and performs final checks without a collector.

Non-goals: No `am start`, launch/relaunch, navigation, force-stop, install/reinstall, ADB restart, phone `ps` map, screenshot, Coupon read/edit/save, import, automatic-save opening, user-10-targeted command, D selector, replay or retry of S02, or production import/extraction/save E2E. Host `/bin/ps` remains permitted solely for process-group containment.

Acceptance criteria: (1) S03 offline packet independently `READY` and fresh exact S03 device authority before runtime; (2) exact device/user/package admission and both target/test installed base APK byte matches; (3) zero launch command in source, command table, and runtime; (4) target absent only with test absent and MainActivity not resumed, then final identity and no collector; (5) target present only with equal UID/owner, corrected proc PID and positive startTicks, test absent, and A/B stable PID/UID/startTicks and focus at least five seconds apart; (6) ordered MAIN/END nonce anchors and zero target AndroidRuntime:E between them for present target; (7) final device/listener and no live helper, privacy-safe normalized evidence, independent runtime review. Any mismatch stops once and consumes S03.

Risk class: HIGH. Release target: Local S03 current-state evidence seal only. Rollback or containment: Preserve the first failure and host containment evidence, stop on any drift, and require a new reviewed identity and authority for later phone action. No retry or cleanup is implied.

## R02 frozen failure and S03 result boundary

S02 R02 identity `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-S02-20261030-R02` is consumed. Its independent failure review SHA-256 is `7a84a8ccdcc28e6cdb25f680546a73c58b981cab9f53e93185b08e3bb6d1c63a`; attempt `930b773b19fcc75bc6f29584bb4ff9a9d03eee0823dc7bec529a7fea6b3363b1`; admission `cc80d491d234cd461afa894aad9ec3332133c6a250fea409ca58d2a6ae889e3c`; APK identity `e1c1f8f1ff4d9826f75db38cfef136bef62435aeac5cd34c63c19c4fc40cefa5`; guardian lifecycle `eb0e4e8eca3281177344fc6503943d65b5ed9f7cd164c55dd81253b58e708879`; failure `360572151ffc3170ced21b4c41ec089a1faa618f437dd8eea2936e8bc4ba1fc6`. Admission and both exact installed APK byte streams matched archived target/test hashes and sizes. Prelaunch reached a present, background target with test absent and successful UID/proc probes, but its normalized identity fields were not persisted on failure. The launch command ran exactly once with exit 0, stderr 0, and stdout 353 bytes. The parser rejected an unretained forbidden-token line after required structured fields were recognized. The exact token, line, launch state, app state, and any subsequent crash are unknown. Guardian saw MAIN, not END, and sealed zero live host helpers; postlaunch, final device/listener, and post-R02 coupon baseline were not run. P02's prior seven-row coupon digest `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9` is historical preservation proof, not a post-R02 comparison.

S03 fresh identity is `CT-E891-D04-POST-S06-RETAINED-COUPON-SMOKE-POSTLAUNCH-S03-20261030-R01`; root `/private/tmp/ct-e891-d04-post-s06-retained-coupon-smoke-postlaunch-s03-20261030-r01`. The packet pins this revision and all frozen lineage, exact argv/caps/source hashes, privacy parsers, guardian lifecycle, and one-shot markers. Recommended total hard deadline is 360 seconds; the present-target collector is bounded by 40 seconds. The command order is: host listener and exact device admission; one read-only hash-only stream for each pinned target/test installed APK; target and test `pidof`; absent branch focus-not-resumed and final identity with no collector; present branch UID/owner/corrected proc-stat and setup focus, then gated main-buffer collector, MAIN nonce, observation A and B each reading target/test PID, UID/owner/proc-stat and package focus with at least five seconds between, guardian target PID/UID, END nonce, zero matching target AndroidRuntime:E, final device/listener and host containment. No `am start` or device `ps` argv is permitted anywhere. Each command runs once and stops on first failure.

Success result names are exactly `CURRENT_STATE_STABLE_RESUMED_NO_CRASH_WINDOW`, `CURRENT_STATE_STABLE_BACKGROUND_NO_CRASH_WINDOW`, or `CURRENT_TARGET_ABSENT_NO_LAUNCH`. None is `SMOKE_PASS`. The packet freezes deterministic content-free failure codes for identity/proc/focus change, test PID, target crash, anchors, privacy/bounds, timeout, and containment. The crash window proves only no matching target AndroidRuntime:E between its anchors; it cannot reconstruct S02's launch-to-failure interval or independently re-prove coupon integrity. A later structural launch-output parser may classify known fields and warning categories without persisting raw text, but that is a separately reviewed future packet; S03 never replays the launch.

## Revision-5 postmortem and future decision

- Incident/failure: S02 R02 consumed one permitted launch and stopped at `LAUNCH_ERROR`; smoke stability remained unproven.
- First loss: The packet launch parser applied a blanket forbidden-token search to bounded stdout and discarded the exact matching line before postlaunch identity, focus, crash, and final proof.
- Root cause: An overbroad parser rule treats any Error, Warning, Exception, or Security token as fatal even after required structured fields pass. The actual matched line and whether it represented a denial or harmless warning are unknown because no normalized line class was retained.
- Why previous process missed it: Offline synthetic launch fixtures covered clean structured output and explicit warning examples, but not the device's 353-byte output or a content-free structural category that could distinguish a terminal launch error from incidental wording.
- Prevention added: S03 removes launch entirely, requires fresh APK identity and current-state PID/focus/crash evidence, and preserves fixed failure categories without raw private bytes.
- Remaining prevention gap: The R02 launch window and exact rejected line are unrecoverable. Post-R02 coupon integrity is not re-proven. Future launch grammar and any new launch require separate Planner review, packet, and exact authority. D recovery rows and production E2E remain unproven.

Decision: If S03 reports target absent or stable background, Planner may consider a separately authorized future launch while acknowledging S01 and S02 already launched. If S03 reports stable resumed, Planner may consider a no-launch follow-up. A current-state success is not a prior smoke pass. Any identity, focus, test PID, crash, privacy, timeout, or containment failure blocks further launch planning until diagnosed.

## Revision-5 delivery and knowledge record

Persisted path/revision: `docs/superpowers/specs/2026-10-30-s01-post-failure-diagnostic.md`, revision 5. Starting branch/base: `feature/qwen-multi-coupon-extraction` at `291153306c91cc759c19558428af24fac259cb28`; verify at commit. Scope is this file only. Local docs commit and independent exact-commit Tester review are the delivery target. Publication: NO; publication authority: NOT GRANTED; PR/base/CI: not selected; merge: NOT AUTHORIZED; cleanup: PRESERVE. No device authority follows from this docs commit. Open questions are current phone state, bounded S03 crash result, and post-R02 coupon integrity. Bounded assumption: historical P02/R03/S01/D02/D03/R02 seals are leads for fresh admission, not current runtime proof. Knowledge-base decision: no separate KB edit for this docs-only revision; this spec records the incident, first loss, cause, missed proof, prevention, and remaining gap. MCP status: unconfigured for this documentation/evidence slice; targeted committed spec and sealed runtime files were read directly.

## Historical revision-4 record (superseded for future action)

The sections below preserve revision-4 S02 intent and evidence history. Their R01 identity, 90-second deadline, conditional launch authorization path, result names, and delivery sequence are historical only. S02 R01 was retired unexecuted; S02 R02 was consumed after one launch. Revision 5 above is the sole current S03 action boundary.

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

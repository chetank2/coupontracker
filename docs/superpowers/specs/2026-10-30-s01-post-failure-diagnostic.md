# Revision 11 — resolver-free foreign-focus diagnostic

Revision: 11 (2026-11-03). Owner: CouponTracker device-verification workflow. Risk class: HIGH because this is a live diagnostic on the retained-real-coupon phone. This section supersedes revision 10 for the next device action; revision 10 remains historical evidence.

## Product Intake and decision

Product Intake provenance: The owner's continuing protected device-verification request; revision-10 D05 intent and exact-commit review; D05's independently reviewed one-shot result; P07's independently reviewed seven-row post-R08 Coupon preservation; and the accepted Planner D06 resolver-free packet. This docs commit grants no phone authority.

User problem: D05 admitted the expected phone, user and trust state and found both target/test processes absent, but its successful `cmd package resolve-activity --components` returned 50 stdout bytes that did not fit the frozen one-component parser. Raw bytes were deliberately discarded, so neither the exact resolver form nor any Home focus was observed. R08's postlaunch A.focus remains unclassified.

User-visible outcome: A fresh, no-launch, read-only D06 diagnostic will classify the shape of one global activity dump and whether a resumed activity can be recognized as foreign to CouponTracker, without resolving or persisting a Home package/component. Its result is a grammar observation, never a retained-coupon smoke pass.

Primary user/workflow: The owner of user 0 on serial `ZD2226NNY9`, moto g82 5G API 33. User 10 remains disabled and untouched. P07's seven-row count/hash match is historical post-R08 preservation, not proof of D06 state or R08 smoke.

Acceptance criteria: (1) Prepare fresh D06 identity `CT-E891-D04-POST-R08-SMOKE-FOCUSFMT-D06-20261103-R01` in `/private/tmp/ct-e891-d04-post-r08-smoke-focusfmt-d06-20261103-r01`, freeze exact commands, caps, structural parser, normalized evidence, lineage and guardian proof, and obtain independent offline READY plus fresh exact D06 user authorization before any phone action; (2) admit the existing listener, exactly one expected device before serial-scoped commands, current user 0 unlocked/awake and global user 10 disabled/parented to 0, then check target and test PID absence; (3) if either PID is present, stop as `TARGET_PROCESS_PRESENT_NO_DIAGNOSTIC` before the dump; (4) if absent, perform exactly one bounded unfiltered global `adb -s ZD2226NNY9 shell -T -n dumpsys activity activities`, classify only structural record shape and foreign-to-target booleans/counters, then recheck target/test PID absence and final device/listener and host containment; (5) persist no raw activity text or hash, Home/CouponTracker package or component names, class, task ID, user names, screenshot or Coupon values; (6) stop at the first grammar, identity, privacy, bounds, timeout, disconnect or containment failure without retry, and independently review the exact runtime result.

Non-goals: No Home resolver, dynamic package-filtered dump, target package-scoped focus query, app launch/navigation, Recents action, force-stop, install/reinstall, ADB restart, logcat, marker, APK stream, C0/C1/Coupon read, coupon import/edit/save, automatic-save opening, user-10-targeted command, D recovery selector, production E2E, smoke-pass claim or replay of D05/R08.

Risk class and release target: HIGH; local normalized D06 diagnostic evidence seal only. Rollback or containment: stop and preserve the first content-free failure, contain/reap all host helpers, never repair device state or retry. Publication: NO; merge: NOT AUTHORIZED; branch cleanup: PRESERVE.

## D05 evidence and D06 result boundary

D05 independent runtime review SHA-256 `529bb10ff6d440212e7aa04542343029ecb2423c4c9e46836a96a9ba2e25e634` and result SHA-256 `f414a004732b19ba3cecefc1d5793145f37c285ef506452cdd1dad84267d8b41` seal `HOME_COMPONENT_GRAMMAR_VARIANT`. D05 ran 13 bounded short commands: `HOME.resolve` exited 0 with 50 stdout bytes and empty stderr; Home focus, post-PID and final device/listener commands did not run. Its pre-PID checks found target/test absent and its guardian contained host helpers. The raw resolver output was not retained or hashed. Exit 0 and byte count do not establish a resolved Home component or a focus state. D05 is consumed and cannot be retried.

The D06 success path has exactly 17 read-only commands: H0 listener; unscoped devices; serial state/model/API/current user; global users pm/verbose; trust/window; target/test PID; one unfiltered global `dumpsys activity activities`; target/test PID recheck; final devices/listener. It never invokes `resolve-activity` or constructs a dynamic package argv. Fixed results are `FOCUSFMT_DIAGNOSTIC_FAILED`, `TARGET_PROCESS_PRESENT_NO_DIAGNOSTIC`, `FOCUS_RECORD_CONFLICT`, `FOCUS_RECORD_GRAMMAR_VARIANT`, `NO_RESUMED_ACTIVITY`, and `FOREIGN_RESUMED_GRAMMAR_MATCH`. A foreign grammar match is a structural observation only; no Home package identity or CouponTracker resumed state is claimed. The packet must freeze deterministic precedence and strict privacy/cap checks before independent review.

P07 independent review SHA-256 `9c463b0dca9e478449dbcca12851800df5e546a36817df37cee8fd5bc70bdd59` and result SHA-256 `f5e7671b098abb85f98a3bf831f4ecd348f6d52ea453dc9ebfc494c87b69b74d` proved seven rows and digest `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9` after R08. D06 does not rerun C1, reconstruct R08's missing B/END/final, prove smoke, run D rows, or prove production import/extraction/save E2E.

## Revision-11 postmortem and knowledge decision

- Incident/failure: D05 stopped after the successful 50-byte Home resolver response failed its strict component parser; the one Home focus query and later commands were not run.
- First loss: Resolver-format validation at the packet-local device-verification boundary.
- Root cause: The accepted D05 parser required one canonical flattened component line, while the actual bounded resolver output did not match. Its exact bytes were discarded for privacy, so the specific formatting difference remains unknown.
- Why previous process missed it: Android 13 source and synthetic fixtures covered the expected `--components` form, but no current device resolver output had been proven before the one-shot command.
- Prevention added: D06 removes the resolver dependency and analyzes one bounded unfiltered global activity dump using only structural counters and foreign-to-target booleans, with process-absence and host-containment gates.
- Remaining prevention gap: D06 has not run; even a foreign resumed-grammar match will not retroactively establish R08's postlaunch focus or smoke continuity. Further app smoke needs its own reviewed packet and fresh authority.

Knowledge-base update required: YES — [Retained-coupon smoke device gates](../../knowledge-base/detailed/retained-coupon-smoke-device-gates.md) records the D05 failure and resolver-free lesson. Postmortem required: YES — completed above and in that page. Delivery is an exact two-file local docs commit only; independent exact-commit Tester review follows. No remote or device action follows. MCP status: unconfigured; codebase-memory-mcp tools were not exposed, so targeted documents and sealed D05 runtime evidence supplied proof.

## Historical revision-10 record (superseded for future device action)

# Revision 10 — no-launch Home focus-format diagnostic

Revision: 10 (2026-11-03). Owner: CouponTracker device-verification workflow. Risk class: HIGH because this is a live read-only query on a retained-real-coupon device. This section supersedes revision 9 for the next device action; prior sections remain historical evidence.

## Product Intake and decision

Product Intake provenance: The owner's instruction to continue the protected retained-coupon verification; R08's independently reviewed one-launch failure; P04 and P05 safe process-present stops; P06's independent offline READY followed by retirement without execution after the owner's Recents swipe; and P07's independently reviewed preservation result. The accepted Planner D05 packet owns the next action. This document grants no phone authority.

User problem: The retained-coupon startup smoke remains unproven because R08 stopped at postlaunch A.focus grammar before observation B, END, or final identity. The rejected focus format was not retained, so app focus and crash status cannot be reconstructed from R08.

User-visible outcome: A fresh, read-only, no-launch diagnostic will classify the current Home activity focus output using normalized structural evidence. It may establish that an exact Home resumed-activity grammar is available for a later smoke packet. It will not report a smoke pass, replay R08, or touch Coupon values.

Primary user/workflow: The owner of user 0 on serial `ZD2226NNY9`, moto g82 5G API 33, with target/test APKs already installed, user 10 disabled and untouched, and seven retained Coupon rows independently rechecked by P07.

Acceptance criteria: (1) Prepare a fresh D05 packet at `/private/tmp/ct-e891-d04-post-r08-smoke-focusfmt-d05-20261103-r01` with identity `CT-E891-D04-POST-R08-SMOKE-FOCUSFMT-D05-20261103-R01`, exact command table, bounded parsers, normalized output allowlist, guardian containment, one-shot markers, and independent offline READY before any phone action; (2) require fresh exact D05 user authorization, existing listener, one expected device before serial-scoped commands, current user-0 unlocked/awake admission, global user-10 disabled/parented-to-0 proof, and stable package identity without install or mutation; (3) query Home focus only through the reviewed read-only diagnostic, classify grammar using counts, recognized structural fields and fixed content-free rejection reasons, and retain no raw focus output, names, task IDs, private strings, or raw-output hash; (4) stop at first identity, process, grammar, bounds, privacy, timeout, disconnect, or containment failure without retry; (5) independently review the exact runtime evidence and report only the sealed diagnostic result. A target process present before the diagnostic is a separate no-diagnostic stop.

Non-goals: No launch, app navigation, focus repair, Recents swipe command, force-stop, reset, ADB restart, install, logcat, screenshot, Coupon read beyond prior P07 count/hash, import/edit/save, automatic-save opening, user-10-targeted command, D selector, production E2E, or smoke-pass claim.

Risk class and release target: HIGH; local privacy-safe D05 diagnostic evidence seal only. Rollback or containment: first failure consumes D05, preserve normalized evidence, contain/reap host helpers, do not repair phone state or retry. Publication: NO; merge: NOT AUTHORIZED; branch cleanup: PRESERVE.

## Evidence and result boundary

P07 independent runtime review SHA-256 `9c463b0dca9e478449dbcca12851800df5e546a36817df37cee8fd5bc70bdd59` and result SHA-256 `f5e7671b098abb85f98a3bf831f4ecd348f6d52ea453dc9ebfc494c87b69b74d` report `POST_R08_COUPON_PRESERVATION_MATCH`: seven `app.coupons` rows, digest `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`, final device/listener match, and host containment. This is a new post-R08 preservation proof. It does not reconstruct R08's missing B/END/final observations or prove that launch was stable. P04 and P05 stopped safely at present target PID before APK/C1/final; P06 was retired unexecuted after the user swiped the app from Recents. The swipe is external provenance, not proof of process eviction, crash freedom, or smoke continuity.

D05 freezes seven possible outcomes: `HOME_RESUMED_GRAMMAR_MATCH`, `HOME_RESOLVED_NOT_RESUMED`, `HOME_COMPONENT_GRAMMAR_VARIANT`, `HOME_FOCUS_GRAMMAR_VARIANT`, `HOME_FOCUS_CONFLICT`, `TARGET_PROCESS_PRESENT_NO_DIAGNOSTIC`, and `FOCUSFMT_DIAGNOSTIC_FAILED`. These are diagnostic classifications only. `HOME_RESUMED_GRAMMAR_MATCH` is a possible future result, not a current fact. Any malformed or ambiguous structural form remains a variant/conflict, never a permissive match. The D05 packet must define deterministic precedence and exact command/grammar/cap contracts before authorization.

## Revision-10 postmortem and knowledge decision

- Incident/failure: R08 performed one fixed MainActivity launch and stopped on postlaunch A.focus grammar before B, END, final identity, or Coupon comparison.
- First loss: An unverified resumed-activity output grammar at the device-verification boundary made the postlaunch focus result unclassifiable.
- Root cause: R08's frozen focus parser did not recognize the device's bounded postlaunch output; the raw form was deliberately discarded for privacy, so its exact structure remains unknown. No app crash or Coupon mutation follows from this evidence.
- Why previous process missed it: Offline fixtures covered previously observed empty/background forms but did not cover the postlaunch Home output; the one-shot gate correctly stopped rather than broadening interpretation at runtime.
- Prevention added: D05 isolates a no-launch, read-only Home focus-format diagnostic with structural counters, explicit variants/conflicts, privacy-safe evidence, guardian containment and independent review. P07 separately established current Coupon preservation.
- Remaining prevention gap: D05 has not run. Even a grammar match cannot supply R08's missing B/END/final or prove smoke, D recovery, or production import/extraction/save E2E. A later launch or smoke claim needs a separately reviewed packet and fresh authority.

Knowledge-base update required: YES — [Retained-coupon smoke device gates](../../knowledge-base/detailed/retained-coupon-smoke-device-gates.md) records P04–P07 and the D05 rule. Postmortem required: YES — completed above and in that page. Delivery is an exact two-file local docs commit only; independent exact-commit Tester review follows. No remote or device action is authorized by this commit. MCP status: unconfigured; codebase-memory-mcp tools were not exposed, so targeted accepted documents and sealed runtime evidence supplied proof.

## Historical revision-9 record (superseded for future device action)

# Revision 9 — post-R08 Coupon preservation gate

Revision: 9 (2026-11-03). Owner: CouponTracker device-verification workflow. Risk class: HIGH. This section supersedes revision 8 for the next device action; historical sections below remain evidence of prior intent.

## Revision-9 Product Intake and decision

Product Intake provenance: The owner's instruction to continue the protected retained-coupon verification; S11's independently reviewed seven-row preservation; D02/D03/D04 diagnostic seals; and R08's independently reviewed one-shot failure after its sole MainActivity launch. The accepted Planner P04 packet persists the next narrow gate. This documentation commit grants no phone authority.

User problem: R08 launched MainActivity once but stopped at postlaunch A.focus grammar before B, END, final identity, or a Coupon comparison. The first loss is missing postlaunch Coupon-preservation proof at the device-verification boundary.

User-visible outcome: Report whether the seven retained Coupon rows still match S11's privacy-safe count/hash after R08, without displaying or changing Coupon values. If the target or test process is present at fresh admission, report `POST_R08_PROCESS_PRESENT_NO_C1` and stop before any C1 or further phone stage. A trustworthy C1 count/hash difference reports `POST_R08_COUPON_PRESERVATION_MISMATCH`; only exact match plus required final proof reports `POST_R08_COUPON_PRESERVATION_MATCH`. No result from P04 is a smoke pass.

Primary user/workflow: The owner of user 0 on serial `ZD2226NNY9`, moto g82 5G API 33, with the already-installed target/test APKs and seven Coupon rows last proven by S11. User 10 remains disabled and untouched.

Acceptance criteria: (1) Prepare immutable P04 identity `CT-E891-D04-POST-S04-R08-PRESERVE-P04-20261103-R01` at `/private/tmp/ct-e891-d04-post-s04-r08-preserve-p04-20261103-r01`, independently review it, and obtain fresh exact P04 authority before phone action; (2) admit the existing listener, one expected device, user 0 unlocked/awake, global user 10 disabled/parented to 0, and pinned installed build identity with no reinstall; (3) check target/test PID absence before the APK/C1 path, stopping as `POST_R08_PROCESS_PRESENT_NO_C1` if either is present, with no force-stop or retry; (4) on the absent branch, verify target/test installed APK identity by bounded hash-only streams against exact size/SHA/signer, recheck the existing listener and both target/test PID absence immediately before exactly one frozen read-only C1-BASELINE with the byte-verified S11 21-key after-capture manifest and both automatic-save flags false; (5) require semantic/JUnit pass and exactly one privacy-safe `app.coupons` count/hash marker, compare rows `7` and SHA-256 `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`; (6) a trustworthy mismatch stops after containment with no further device reads, while only an exact match proceeds to post-C1 absent PID, final device/listener identity and no live helper; (7) preserve normalized mode-0600 evidence only, independently seal the runtime result, and never treat source or host tests as phone proof.

Non-goals: No R08 replay, new launch, focus diagnostic, collector, marker, logcat, app navigation, coupon content, screenshot, import/edit/save, automatic-save opening, install/reinstall, force-stop, reset/reboot, ADB restart, user-10-targeted command, D recovery row, production extraction E2E, or cleanup of consumed evidence.

Risk class and release target: HIGH; a local P04 preservation evidence seal only. Rollback or containment: stop at the first mismatch, identity drift, privacy or bounds failure, disconnect, timeout, or live helper; preserve first-failure evidence and mark P04 consumed. A new action needs another reviewed identity and authority. Publication: NO. Merge: NOT AUTHORIZED. Branch cleanup: PRESERVE.

## R08 first loss and P04 evidence boundary

R08 independent failure review SHA-256 `ef2df2786c5da8d5f75aa4a6b3b5a8ecd027d1923e3ec45f68d37c0334c6fb76` verifies attempt `5ffa9e39bf02243318d7fc901ad8fc9cc1994fc7bd4f070be38c3b03d2dca534`, failure `1784bbc2aae9530f6836b87ed1a3555a18f79db3b67904494c41bedaf9c6e66c`, guardian `6f885a62bc61faca9b75e3eb747e4933a0039edee388572f2c2fc39633af4f43`, admission `cc80d491d234cd461afa894aad9ec3332133c6a250fea409ca58d2a6ae889e3c`, APK identity `e1c1f8f1ff4d9826f75db38cfef136bef62435aeac5cd34c63c19c4fc40cefa5`, and prelaunch `56a7a597d70510bcfaca60c9f8edc3fba17bcc1ae6ad197c06670d8dc6b0f221`. R08 admitted the device and exact APK bytes, proved prelaunch target/test PID absence and `EMPTY_DISPLAY_WRAPPED` focus, started its main-buffer collector, wrote MAIN, and invoked the fixed launcher once. Launch exited 0 with 278 stdout bytes and no stderr. A target PID, test PID, UID, and proc-stat commands completed, then A.focus returned exit 0, 16,120 stdout bytes, no stderr and failed `FOCUS_GRAMMAR`. The raw focus form and whether MainActivity was resumed are unknown. B, END, final identity and success were not reached. Guardian contained all helpers; R08 is consumed and cannot be retried.

S11 independent review SHA-256 `ac29c9c3fab50dcf213d72b9d6bd595478db57a8b2aacf5923d57e681e23d43d` and result SHA-256 `e8820657820f6ecfe7e077f8ba95ef125a824c410a1a89b034fe234406c08497` prove the prior seven-row digest. Its freshly created after-capture manifest SHA-256 is `af3234730f79283a53ce2e976ec222e94ea3d80fb1501ef99bf33e0cbb9abd11`; frozen C1 driver SHA-256 is `5b0857f396ea0c84135373a78d088724bd06b1f4218d5e95d0cc32d1792d6339`. P04 must verify the actual manifest bytes and current device/build identity before its one C1, with no C0 or C1-CAPTURE replay; hashes alone do not reconstruct missing bytes. C1 is bounded by 180 seconds, 4 MiB stdout, 64 KiB stderr and 8 KiB line within a 420-second campaign. The packet must freeze exact argv, caps, one-shot topology, semantic parser, result precedence and privacy evidence before authority. The accepted maximum success path is 25 short commands, two APK hash streams and one C1. No coupon values or raw instrument output/hashes persist.

The process-present branch stops before APK streams, C1, focus or final device checks. A valid C1 count/hash mismatch stops after host containment and does not perform post-C1 PID/final checks; the seal must say those checks were not run. Only an exact count/hash match may advance to final proof. P04 is preservation evidence, not a retrospective reconstruction of R08's launch or crash window, a smoke pass, D recovery, or production E2E. Further focus diagnosis or a new smoke attempt requires separate Planner review and exact authority.

## Revision-9 postmortem and knowledge decision

- Incident/failure: R08 performed its one allowed launch, then failed at A.focus grammar and stopped before B, END and final identity. No postlaunch Coupon comparison was made.
- First loss: The device-verification sequence lacked a post-R08 C1 preservation gate; its A.focus parser failure cannot answer whether Coupon data changed.
- Root cause: R08's postlaunch focus format exceeded its frozen parser while its privacy-safe failure record discarded raw focus bytes. The exact rejected form and app state are unknown. Missing Coupon proof is a separate, proven evidence gap; no Coupon mutation or app crash is inferred.
- Why previous process missed it: The smoke packet rightly stopped at its first grammar failure, and prior S11 count/hash was measured before R08's launch. Treating S11 as postlaunch proof would erase the temporal boundary.
- Prevention added: P04 places a fresh process-absence gate and one bounded, read-only, automatic-save-disabled C1 count/hash comparison before any further smoke planning, with mismatch stop and independent seal.
- Remaining prevention gap: Until P04 runs and is independently reviewed, post-R08 Coupon integrity is UNKNOWN. Even a match cannot prove R08 focus stability, D rows, or production E2E; a future focus parser needs its own diagnosis and regression evidence.

Knowledge-base update required: YES — [Retained-coupon smoke device gates](../../knowledge-base/detailed/retained-coupon-smoke-device-gates.md) records D02, D03, D04 and R08 device lessons without editing the dirty dynamic-memory file. Postmortem required: YES — completed above and in that focused knowledge-base page. This is a documentation and product-intent commit only; it changes no Android behavior or device packet. Local commit scope is exactly this spec and the new knowledge-base page on `feature/qwen-multi-coupon-extraction` from `7ddcd8db0376a5caca72983100110dcc1018913c`. Independent exact-commit Tester review follows. No publication, PR, merge, cleanup, or phone authority follows from this commit. MCP status: unconfigured; codebase-memory-mcp tools were not exposed, so the accepted sealed evidence and targeted docs supplied proof.

## Historical revision-8 record (superseded for future device action)

# S01 follow-up retained-coupon smoke

Identity: `CT-E891-D04-POST-S11-RETAINED-COUPON-SMOKE-S04-20261102-R01`
Revision: 8 (cold-only retained-coupon smoke after S11 preservation)
Date: 2026-11-02
Owner: CouponTracker device-verification workflow
Risk class: HIGH — one retained-real-coupon app launch needs current preservation, cold-state, and bounded postlaunch proof.

## Revision-8 Product Intake and decision

Product Intake provenance: The owner's request to continue D04 verification; S02 R02's consumed launch and overbroad output-parser failure; S03's later absent-target result; the revision-7 fresh-bootstrap intent; and S11's independently READY runtime preservation seal. This revision persists the next conditional smoke gate. It authorizes no phone command by itself.

User problem: S11 restored current seven-row Coupon preservation, but retained-coupon smoke remains unproven after R02's overbroad launch parser. The first loss is missing structurally bounded cold-launch proof at the device-verification boundary.

User-visible outcome: After fresh admission and proof that the target and test processes are absent and MainActivity is not resumed, launch the installed app exactly once through its fixed MAIN/LAUNCHER component. Report a smoke pass only after structural launch-output validation, two stable main-process identity and resumed-focus observations at least five host-monotonic seconds apart, no target crash between nonce anchors, and final device/listener/helper containment proof. A failed or uncertain step consumes S04 without retry.

Primary user/workflow: The owner of user 0 on serial `ZD2226NNY9`, moto g82 5G API 33. User 10 remains disabled and untouched. The corrected target/test APKs stay installed; no reinstall or user-data edit is part of this gate.

Severity or business value: HIGH. A launch status alone cannot prove stable retained-coupon app startup. This one-shot gate gives the owner a privacy-safe answer about the app's cold startup after S11 proved the retained Coupon count/hash.

User story: As the device owner, I want one bounded app startup check with my retained coupons present, without exposing or editing their contents.

In scope: A fresh S04 offline packet, independent packet review, fresh exact S04 device authorization, one existing-listener check, staged one-device admission before serial-scoped commands, exact target/test installed identity, current target/test PID absence and non-resumed MainActivity, one fixed cold launch, main-buffer nonce-anchored crash monitor, two postlaunch main PID/UID/startTicks/focus observations, and final device/listener/guardian proof. The packet must freeze exact argv, caps, parser, output allowlist, stage order, and content-free failure codes before authority.

Non-goals: No warm/hot launch, second launch or retry, force-stop, navigation, screenshot, Coupon values, coupon import/edit/save, automatic-save opening, APK install/reinstall, ADB restart, reset/reboot, user-10-targeted command, D recovery selector, production extraction E2E, or post-S04 Coupon-integrity claim. A smoke pass is neither D-row proof nor import/extraction/save E2E.

Acceptance criteria: (1) Pin the exact S11 independent review and its fresh manifests/result, with no S08 byte-continuity claim; (2) independently review an immutable S04 packet and obtain fresh exact S04 device authority; (3) H0/admission parse one unscoped `adb devices -l` immediately before any `adb -s`, require exact serial/model/API/user0/unlocked-awake/user10-disabled-parent0/no extras and installed target/test byte identity, then prove absent target/test PIDs and non-resumed MainActivity; (4) one MAIN nonce, one fixed MAIN/LAUNCHER `am start --user 0 -W`, and one END nonce, with no extra launch data or extras; (5) accept only the frozen Android 13 structural `am` grammar below and `LaunchState: COLD`; (6) observe the same positive main PID/UID/startTicks and unique resumed user-0 MainActivity twice at least five seconds apart, with test PID absent, zero target `AndroidRuntime:E` in the anchored main-buffer window, and no raw log persistence; (7) require final exact device/listener identity and guardian containment, then seal only normalized evidence; (8) any prelaunch drift, launch grammar/status mismatch, process/focus/crash ambiguity, privacy/bounds/timeout/containment failure stops once and is never a smoke pass. No S04 action changes or re-proves the S11 Coupon table.

Risk/release/containment: HIGH. Release target is a local S04 smoke evidence seal only after independent offline READY and fresh exact user/device authority. Preserve partial privacy-safe evidence on first failure, stop without retry or state repair, and require a new reviewed identity for any later launch. Publication: NO; merge: NOT AUTHORIZED; branch cleanup: PRESERVE.

## S11 preservation prerequisite and S04 cold-only contract

S11 identity `CT-E891-D04-R0C-S11-FRESH-BOOTSTRAP-20261102-R01` completed one attempt and was independently `READY`; review SHA-256 `ac29c9c3fab50dcf213d72b9d6bd595478db57a8b2aacf5923d57e681e23d43d`. Its result SHA-256 `e8820657820f6ecfe7e077f8ba95ef125a824c410a1a89b034fe234406c08497` records seven `app.coupons` rows with digest `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`, semantic/JUnit pass, both automatic-save flags false, absent target/test PIDs, and final identity/host containment. Fresh S11 manifest SHA-256 values are bootstrap `7894f7d129d6496de2a28c3bb2c4187d47f3c48de66b7a29683e9631dfd1ced1`, after-capture `af3234730f79283a53ce2e976ec222e94ea3d80fb1501ef99bf33e0cbb9abd11`, and after-baseline `4883bb684beabe83a40eeedf1bfa58f1baf633f5801932d112afa74d92e401c0`. The after-capture digest happens to equal S08's missing expected digest; the S11 bytes were freshly created and provide no S08 continuity or reconstruction proof.

S04 identity is `CT-E891-D04-POST-S11-RETAINED-COUPON-SMOKE-S04-20261102-R01`; root `/private/tmp/ct-e891-d04-post-s11-retained-coupon-smoke-s04-20261102-r01`. Device admission must recheck current absence of both target and test PIDs and that MainActivity is not resumed. A present/background target, already-resumed MainActivity, or ambiguous focus stops before collector, marker, or launch; the S11 post-test PID observation is historical, not S04 prelaunch proof. The packet uses a bounded guardian to register/ACK/GO each command and the main-buffer collector, contain process groups on all exits, and retain normalized evidence only. The fixed launch is `adb -s ZD2226NNY9 shell am start --user 0 -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.example.coupontracker/.ui.activity.MainActivity` exactly once, without extras or data.

The launch parser must accept exactly one line each in this order: `Starting: Intent { act=android.intent.action.MAIN cat=[android.intent.category.LAUNCHER] cmp=com.example.coupontracker/.ui.activity.MainActivity }`, `Status: ok`, `LaunchState: COLD`, `Activity: com.example.coupontracker/.ui.activity.MainActivity`, optional `TotalTime: <canonical nonnegative int64>`, required `WaitTime: <canonical nonnegative int64>`, and `Complete`; one terminal newline is allowed. A canonical time token is `0` or `[1-9][0-9]{0,18}` with numeric value at most `9223372036854775807`. It rejects blank/unknown/duplicate lines, `ThisTime`, warnings/errors/security/exception text as separate lines, malformed intent/component/number syntax, nonzero command exit, and any `WARM` or `HOT` state. The exact accepted Intent line and Android 13 parser grammar must be frozen in the packet against AOSP `android-13.0.0_r75` source: `ActivityManagerShellCommand.java` SHA-256 `6c67a64257b79d217a05a03778492092a3965f04bb6f9bfdfcb94cdbeb35ec00` and `Intent.java` SHA-256 `d8d94334610baf3666419ab294c1517f2cd928256571030b86fb11a3a3c2aa84`. Those hashes are source provenance, not a substitute for packet parser tests on the exact device-output contract.

Postlaunch observations A and B each use fixed target/test `pidof`, target `run-as ... id -u`, target toybox UID stat on `/proc/<pid>`, corrected toybox `cat /proc/<pid>/stat`, and package-scoped focus. Require exactly one positive main target PID, no test PID, matching positive UID and proc PID/startTicks, identical `(PID, UID, startTicks)` across A/B, and a unique resumed user-0 MainActivity in both. Require B at least five host-monotonic seconds after A. The main-buffer monitor requires exactly ordered same-nonce MAIN/END anchors and zero target PID/UID `AndroidRuntime:E` between them. Final exact device listing and existing listener must match admission; no helper may remain live. Persist booleans, IDs, timing, counts, and content-free failure enums only; never raw `am`, dumpsys, logcat, package, proc, or Coupon output or hashes of those raw bytes.

## Revision-8 postmortem, decision, and delivery

- Incident/failure: S02 R02 performed its sole app launch, but its blanket Error/Warning/Exception/Security token check rejected an unretained line before postlaunch process, focus, crash, and final proof. S03 later found the target absent; S11 restored a fresh seven-row Coupon baseline. Retained-coupon smoke remains unproven.
- First loss: The R02 launch-output parser discarded the exact line and stopped before the structural launch and postlaunch evidence boundary.
- Root cause: The blanket token predicate was broader than the Android 13 `am start -W` output grammar; the exact rejected line is unavailable, so no app crash or device-output defect is inferred.
- Why previous process missed it: Offline parser cases did not distinguish structural launch fields from incidental token substrings in a valid line, and the privacy-safe failure seal retained no normalized line category.
- Prevention added: S04 freezes a line-by-line Android 13 grammar, cold-only precondition, one launch, two independent postlaunch identity/focus observations, nonce-anchored crash monitor, and final containment evidence before smoke PASS.
- Remaining prevention gap: S04 has not run and needs independent packet READY plus fresh exact device authority. A pass will not re-prove Coupon integrity after the launch, D recovery rows, or production E2E.

Decision: Only an independently READY offline S04 packet and fresh exact S04 authority may open the one cold launch. Any present/background/resumed/ambiguous prelaunch state or first failed step seals a stop and consumes the identity. The next action after a pass is independent evidence review; no automatic D-row or production-E2E transition follows.

Delivery and knowledge record: This revision is a one-file product-intent and incident update on `feature/qwen-multi-coupon-extraction` from base `c32af6b84dafe12073db91fa9c25704e3c6d1895`. Local docs commit and independent exact-commit Tester review are the delivery target. Publication is NO; merge is NOT AUTHORIZED; cleanup is PRESERVE. The durable lesson is to pin a structural command-output grammar before a one-shot launch and to keep preservation, smoke, D recovery, and production E2E as separate proofs. No separate KB edit is required for this docs-only slice because this section records the incident, first loss, cause, missed gate, prevention, and remaining gap. MCP status: unconfigured for the documentation/evidence slice; S11 sealed artifacts and accepted source provenance were inspected directly.

### Revision-8 delivery correction

Commit `2db645bd3a4c9715b66aaa472042655c10756561` preserved the revision-8 product content, but its required `Problem:` line used U+2019 in `R02’s` instead of the canonical ASCII apostrophe. That commit is a superseded delivery attempt for exact-message acceptance. This additive child records the canonical statement without changing the S04 product or runtime contract:

Problem: S11 restored current seven-row Coupon preservation, but retained-coupon smoke remains unproven after R02's overbroad launch parser; the first loss is missing structurally bounded cold-launch proof at the device-verification boundary.

Neither commit grants device authority. Offline S04 packet review and fresh exact S04 authorization remain separate gates.

## Historical revision-7 through revision-4 record (superseded for future action)

The sections below retain earlier product intent and evidence. Revision 7's S09 plan was consumed at admission; S10 stopped at zero-device admission; S11 completed fresh seven-row preservation. Revision 8 above is the current S04 action boundary and grants no phone command.

## Revision-7 Product Intake and decision

Product Intake provenance: The user's request to continue D04 retained-coupon verification; revision-6 P03 intent; the P03 offline blocker caused by absent S08 `after-capture.json`; the accepted Planner S09 fresh-bootstrap packet; and the committed `scripts/d04_r0c` sources last changed by `cdbe6010e3f0d86d4504dd72bac247f3de76fa1b`. This spec persists new product intent. It grants no phone command.

User problem: P03 cannot construct its frozen C1 invocation because the S08 after-capture manifest is absent from every surviving accessible artifact. The expected SHA-256 `af3234730f79283a53ce2e976ec222e94ea3d80fb1501ef99bf33e0cbb9abd11` survives as metadata, but the 21-key bytes do not. S08 currently retains a C1 driver and target APK only; accessible-root and repository searches found no byte-exact manifest. P03 is `BLOCKED_UNEXECUTED_MISSING_IMMUTABLE_MANIFEST`; it made no phone attempt. Neither that hash nor prior fields may be used to reconstruct the missing file.

User-visible outcome: Obtain a new, privacy-safe, independently reviewed current Coupon count/hash lineage. S09 first proves current device, APK, and model identity and a fresh C0 count of seven. It creates a new canonical 21-key bootstrap from current C0/APK evidence, captures current package identity once, creates a new after-capture manifest, then runs one C1 baseline with automatic saving disabled. Only exact seven-row/digest match may proceed to after-baseline and D00/finalization. A mismatch is a sealed stop and blocks later smoke.

Primary user/workflow: The owner of user 0 on serial `ZD2226NNY9`, moto g82 5G API 33. User 10 remains disabled, globally verified, and untouched. Seven retained Coupon rows were last proven by P02 before R02's app launch; their current integrity is UNKNOWN until S09 succeeds.

Severity or business value: Missing immutable manifest bytes make P03's accepted invocation impossible and could lead to fabricated continuity. A fresh bootstrap creates a new evidence lineage from current read-only device facts before any future retained-coupon launch planning.

User story: As the device owner, I want a fresh count/hash check of my retained coupons after the prior app launch, with exact device/build identity and no exposure or edits of coupon values.

In scope: Fresh S09 offline packet and independent review, fresh exact S09 device authorization, host listener and normalized admission with hash-only target/test installed APK streams and absent target/test PIDs, one nonce-anchored C0 identity snapshot, new canonical bootstrap and after-capture manifests, exactly one C1-CAPTURE and one C1-BASELINE, privacy-safe count/hash comparison, and match-only after-baseline, offline D00/finalize, final PID/device/listener and helper-containment proof. The package and model evidence comes from fresh C0 and pinned committed `scripts/d04_r0c` logic; S09 does not claim S08 byte continuity.

Non-goals: No reconstruction of S08's missing manifest, P03 replay, Coupon values, screenshot, import, edit, save, automatic-save opening, app smoke launch, S04 preparation or phone action, D recovery selector, production extraction E2E, install/reinstall, force-stop, reset, reboot, ADB restart, user-10-targeted command, or cleanup of prior evidence. D00 is a bootstrap/finalization proof, not one of the four D recovery rows.

Acceptance criteria: (1) A fresh S09 packet independently READY and fresh exact authority before phone action; (2) pin committed source Git blobs and exact current listener/device/user0/unlocked-awake/user10-disabled/APK/model identity with absent target/test PIDs; (3) one current-invocation nonce-anchored C0 snapshot with normalized identity-record SHA, immutable prefix, model-stat SHA, and Coupon count, stopping as a normalized mismatch before C1 if count is not seven; (4) `r0c_manifest.py` constructs a closed 21-key bootstrap from fresh C0/APK evidence and fixed commits/trees/package/device, with `lastUpdateTime=0` and zero app digest/table placeholders; (5) one 90-second C1-CAPTURE without host manifest, frozen package-identity grammar, and a new exclusive mode-0600 after-capture manifest/hash; (6) one 180-second C1-BASELINE with that new manifest, both automatic-save flags false, semantic/JUnit PASS and exactly one app.coupons marker; (7) only seven rows and SHA-256 `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9` may proceed to a new after-baseline manifest, offline D00/finalize, and final absent PIDs/exact device/listener/no live helpers; (8) any count/hash mismatch or uncertain identity, grammar, privacy, timeout, or containment proof stops once, preserves normalized evidence, and consumes S09. Raw C0/logcat/C1 transcripts and APK bytes remain transient and are never persisted or hashed as raw private output.

Risk class: HIGH. Release target: Local S09 fresh-bootstrap and post-R02 preservation evidence seal only. Rollback or containment: Stop first mismatch or failure, preserve partial privacy-safe evidence, and require a new reviewed identity/authority for any later phone action. No retry, reconstruction, reset, or S04 planning follows automatically.

## Missing S08 bytes and fresh S09 lineage

The expected S08 after-capture SHA-256 was `af3234730f79283a53ce2e976ec222e94ea3d80fb1501ef99bf33e0cbb9abd11`. The accepted byte audit found no surviving accessible `after-capture.json`; the S08 root currently contains `run_c1_device_matrix.py` and `target.base.apk` only. The P03 offline draft root is unsealed, with no attempt marker or device command. P03 status is `BLOCKED_UNEXECUTED_MISSING_IMMUTABLE_MANIFEST`. The S08 hash is useful as failure provenance, not an authority to fabricate a manifest. S09 is a new evidence identity, not a continuation or replacement of S08 bytes.

S09 identity is `CT-E891-D04-R0C-S09-FRESH-BOOTSTRAP-20261102-R01`; root `/private/tmp/ct-e891-d04-r0c-s09-fresh-bootstrap-20261102-r01`. The source owner is committed `scripts/d04_r0c` at `cdbe6010e3f0d86d4504dd72bac247f3de76fa1b`, plus byte-verified frozen C1/D driver inputs where invoked. The packet must pin exact Git object IDs, source hashes, Python/runtime, command argv/caps, manifest schemas, privacy gates, and lifecycle. No dirty worktree source is authoritative for runtime behavior without a frozen Git object proof. The old P02 seven-row digest is the expected comparison, not a current-state claim.

The sequence is: H0 existing listener; normalized exact admission and hash-only installed APK streams, with target/test PIDs absent; one nonce-anchored C0 identity/count snapshot using the committed C0 contract; `r0c_manifest.py` compiles a new closed 21-key `bootstrap.json` from fresh C0/APK evidence with fixed build identities, lastUpdateTime zero and zero app digest/table placeholders; one C1-CAPTURE within 90 seconds with no host manifest; frozen refresh creates and retains a new 21-key `after-capture.json` and SHA-256; one C1-BASELINE within 180 seconds with the new after-capture manifest and both auto-save flags false; compare exactly one app.coupons marker with seven rows and digest `dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9`. A C0 count mismatch stops before C1. A valid C1 count/digest mismatch is sealed and stops before further device/final checks. Only a match permits `after-baseline.json`, offline D00/finalization, post target/test PID absence, and final exact device/listener/host containment checks. P03's original four-stage invocation remains retired unexecuted.

Output is normalized and private: count/hash and identity/model-stat digests, manifest hashes and approved fields, semantic PASS and immutable commit/tree, bounded command status, and host lifecycle only. No Coupon values, raw instrumentation/logcat/package/proc text, raw transcript hash, local APK pull, or user-10-targeted read may persist. Each result must distinguish match, valid mismatch, and failed/unknown proof. A fresh match is necessary before Planner may consider a conditional cold-only S04 successor; it is not itself S04 authority or smoke proof. The four D recovery rows and production E2E remain separate and unproven.

## Revision-7 postmortem and future decision

- Incident/failure: P03 could not build its frozen C1 invocation offline because the S08 after-capture manifest bytes were missing; no P03 device attempt occurred.
- First loss: The immutable 21-key after-capture bytes were absent at the preservation-lineage boundary, despite a surviving expected SHA-256.
- Root cause: Loss of the required temporary manifest artifact is proven; how or when those bytes disappeared is unknown from surviving evidence. No prior P03 runtime or phone failure is inferred.
- Why previous process missed it: Planning relied on S08's sealed hash and P02's prior successful use of the file; P03 offline derivation exposed that the actual bytes were no longer accessible. A hash cannot substitute for the file.
- Prevention added: S09 establishes a fresh C0, canonical bootstrap, C1-CAPTURE, and after-capture manifest under a new identity before C1-BASELINE, with exact byte/source checks and no continuity claim.
- Remaining prevention gap: S09 has not run or been independently sealed. Current Coupon integrity after R02 is unknown; even a fresh match does not prove S02's launch stability, D recovery, or production E2E. Future temporary-artifact retention still requires explicit evidence management.

Decision: P03 is blocked unexecuted and must not be resumed or reconstructed. S09 may be prepared offline only from the accepted Planner packet; phone action requires independent packet READY and fresh exact authority. A C0/C1 mismatch or uncertain proof blocks S04. A fully sealed S09 match may open a separate Planner decision on a cold-only S04 packet, with current target absence rechecked at that future admission. No smoke launch is authorized by S09 or this documentation commit.

## Revision-7 delivery and knowledge record

Persisted path/revision: `docs/superpowers/specs/2026-10-30-s01-post-failure-diagnostic.md`, revision 7. Starting branch/base: `feature/qwen-multi-coupon-extraction` at `15caaa5ce92f250757dadac2ccf8d29be183d58a`; verify at commit. Scope is this file only. Local docs commit and independent exact-commit Tester review are the delivery target. Publication: NO; publication authority: NOT GRANTED; PR/base/CI: not selected; merge: NOT AUTHORIZED; cleanup: PRESERVE. No device authority follows from this commit. Open questions: fresh C0 count/identity, new C1-CAPTURE package identity, post-R02 Coupon count/hash, and future current target absence. Bounded assumption: earlier P02/S03/R02 seals establish historical context only. Knowledge-base decision: no separate KB edit for this docs-only revision; this spec records the missing-artifact incident, first loss, cause, missed proof, prevention, and gap. MCP status: unconfigured for this documentation/evidence slice; targeted committed source and preserved runtime evidence were read directly.

## Historical revision-6 through revision-4 record (superseded for future action)

The sections below retain prior product intent and consumed evidence. Their P03 C1 plan depended on missing S08 manifest bytes and is blocked unexecuted. Their S02/S03 smoke boundaries are historical. Revision 8 above owns the conditional S04 action boundary and grants no phone command by itself.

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

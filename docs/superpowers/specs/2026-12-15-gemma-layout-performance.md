# Gemma layout performance and measured recovery

Revision 1 · 2026-12-15 · CouponTracker orchestrator · HIGH risk

Phone users need the entire visible coupon when the deterministic layout
has no owned crop. The user asked to repair boundary validation and reduce
Gemma latency. The previous five development screens exercised an extra
diagnostic call only, averaging 28.19 seconds. All returned parsed seeds,
but none produced a usable measured proposal.

## Acceptance

Keep the one-shot layout request, strict v2 response, original image transform,
closure, peer, ownership and save guards. Rank nearby measured edges for
approximate outer boxes independently of the OCR interior search. Reject
ambiguity and preserve typed failure. No merchant, fixture or coordinate rules.
Measure seeds, selected pixel boundaries, rejection reasons and timing on the
same five, with matched model and device. Compare all five valid generations,
mean and median latency, target overlap, unsafe proposals and call count.
Distinguish diagnostic results from actual recovery. Check natural fallback
on available controls and require independent fresh screenshots before any
future rollout. Keep all automatic-save flags closed.

## Delivery

Local commit only on codex/gemma-layout-performance from 3f0e569ff33c9337aef9d1f6febe186ea9f56fbf.
Revert this isolated commit if pipeline safety or performance regresses.
No changes to owner data, model, budgets, Room, OCR behavior or release gates.

## Revision 2 · 2026-12-15 · HIGH risk

On f1a0de85f the device reported malformed output and then a timeout.
No diagnostic seed coordinates were available for replay. The prompt
example used invalid JSON. Restore valid JSON with replaceable nulls,
preserve integer percentage semantics, and record elapsed attempt time
even for failure. Limit parser diagnostics to enums and allowlisted reasons.
Keep generation count, transport, timeout and strict parser unchanged.

On the same five original images, simulated percentage perturbations
showed that proximity can still select a control or a neighboring panel.
Require both ends of all four measured sides to have direct pixel support
and reject paired rails that continue immediately beyond a proposed edge.
Apply this only to rough hints before ranking. Keep OCR behavior unchanged.
Recover both regressions, retain the 19 previous matches and add no new
incorrect proposals across the 35 simulated hints (two pixels per side).
Measure actual phone results separately from simulations. No release,
device-data change or automatic saving is authorized by this revision.
Revert this second local commit independently if regressions appear.

## Revision 3 · 2026-12-15 · HIGH risk

Avoid a measured classification request when even a positive model
answer cannot establish ownership. The scope is limited to nonempty
measured proposals with no locally corroborated proposal, including
grid evidence, no complete validated unambiguous region, and no selected
region. Exit before preparing Gemma or reserving a call. Report a fixed
policy skip and counts only. Preserve OCR, all exclusion zones and
restoration of the first detector's unowned results.

Tests must cover an offer with expiry only, a form, primary restoration,
true rough recovery, owned and mixed candidates, corroborated timeouts
and grids. Keep geometry, prompts, model runtime, authority and saving
unchanged. Measure avoided requests separately from native latency.
Record this as a local change on 3f49c5f4df8d37b502bc901c09e3ddce5f0fb24d.
Revert this commit alone if a viable request is lost.

## Revision 4 · 2026-12-15 · HIGH risk

Restore the exact rough layout wording of the five previously parseable
diagnostics at 3f0e569ff33c9337aef9d1f6febe186ea9f56fbf. The latest
attempt timed out before refinement. Native timings varied and cannot
isolate the effect of wording. Keep the stricter measured boundaries,
request admission, OCR, parser, model budgets and closed save gates.

Verify byte equality of the prompt file and the full text sent by the
adapter with the configured maximum. Check layout, grid and closure
regressions, both APK pairs and the host suite. The five previous calls
produced zero refined proposals. Count actual fallback recovery only
after a real request produces a newly usable measured crop. Independent
unseen screenshots remain necessary for any future rollout. Revert
this local revision alone if it regresses from f8e89f2fa.

## Revision 5 · 2026-12-15 · HIGH risk

The five development diagnostics returned the same box despite different
coupon positions. Give the rough request a choice of visible screenshot
edges. Derive axis labels from the original pixels, draw readable ticks
outside the complete screenshot, and accept only the current request's
integer choices on the proper axis. Keep the unframed request when there
are too few labels. Preserve the image limit, ownership, admission,
one-call budget, strict v2 envelope and original-pixel closure checks.
Labels are search hints only. No field or save authority changes.

Check layout shifts, nearby grid edges, sparse input, bitmap lifecycle,
content mapping, cancellation, malformed and stale choices, and unchanged
measured classification. In host replay, produce the frames before
consulting the references. Score marker availability, simulated nearest
choices and refined geometry separately. Compare the repeated prior
answer and retain the synthetic geometry controls. Use only the five
known images, grid, popup and form for this development replay. Model
behavior, latency and unseen recovery require later independent evidence.
Local only. Revert this revision independently to return to 88c4dabda.

## Revision 6 · 2026-12-15 · HIGH risk

Restrict production layout requests to classification of existing,
eligible measured coupons by stable ID. With no eligible measurement,
return POLICY_SKIPPED and NO_MEASURED_CANDIDATES before any model
preparation, reservation or rendering. Keep prior exclusions, including
the primary detector's evidence on unsuccessful recovery. Use an excluded
sentinel for a blank result. Preserve NO_CORROBORATED_MEASURED_ROLE,
independent grid evidence, the single-use lease and typed failures.

Only independently supported, isolated crops may reach field OCR.
Keep uncertain values editable through existing review and validation.
With no ready crop the existing worker reports REVIEW_REQUIRED with
LAYOUT_UNRESOLVED. Never ask users to draw boxes. No automatic save,
manual crop or new write path. Remove the experimental marker contract.
The previous unmarked request remains available for explicit diagnostics.

Verify zero-ID behavior and absence of calls, admission and settlement.
Cover measured classification, unknown and partial results, grid and
overlap guards, a selected crop with conflicting code readings, and
unavailable, timed out and cancelled requests. Require host tests,
debug assemblies and candidate invariants. Local development evidence
only. No speed, unseen recovery or rollout claim. Revert this revision
independently to return to 7fb21e835.

## Revision 7 — recover an embedded bordered coupon (HIGH, local development only)

Android screenshot users should reach isolated crop OCR and editable review without drawing a box. On the existing zero-ID skip, or one unowned complete uncorroborated outer card only, try a bounded independent original-pixel contour measurement. The development replay found one such card cutting both sides of the tilted ticket. A shared local offer and populated labeled code must be wholly inside the intersection to replace that hypothesis. Keep it intact on failure. Preserve exclusions, grids, deterministic selection, existing ownership and measured calls.

Require an unambiguous closed surface, aligned directly from opposite edges with real margins, and local offer and redemption anchors. Reject incomplete, continued, unsafe or conflicting surfaces. Classify a single stable measured ID once under the existing budget and remeasure before any promotion. A model cannot supply coordinates or fields here. Only the selected original crop feeds field extraction. Uncertain values stay editable, unresolved layouts write nothing and automatic saving stays closed.

Prove the pre/post change with synthetic geometry, admission and isolated OCR tests plus a development replay of the ticket, popup, form and grid with recorded OCR and a simulated classifier. Require Java 17 host tests, both debug assemblies, invariants and whitespace checks. No device, corpus or production claim. Roll back this revision as one local commit to restore revision 6 skips.

## Revision 8 — gallery review of grouped surfaces (HIGH, local only)

Support a missed offer whose attached dated expiry was cut off at a divider or whose lower action forms a separate panel. Restrict discovery to initial authoritative gallery review with unowned recovery and the existing grid review eligibility. After ordinary measurement and revision 7 fail, require a unique offer, measured edges and aligned rails enclosing an attached expiry band, or a separately measured action with just one dated expiry between it and the offer. A structured detail page must have a real independent outer boundary. A whole page, independent expiry alone, detached text or ambiguous peers cannot qualify.

Use the original-pixel closure verifier and actual peers, repeat the proof after a single complete coupon ID decision, and restore earlier evidence whenever confirmation fails. Never supply a field value, absence, manual crop, alternate model coordinates or a write. Keep save gates closed. Test synthetic negatives and prior controls, replay the eight development layouts with recorded line and word OCR, and build a separately opted-in disposable Android probe for natural routing, crop OCR and review evidence. Require Java 17 debug tests, both APK assemblies, candidate invariants and whitespace checks. Device evidence is separate from development doubles. Revert this one change to restore revision 7.

## Revision 9 — isolated ticket beside an unresolved panel (HIGH, local only)

Initial authoritative gallery review may encounter one unowned panel above or beside a complete bordered ticket. Preserve the earlier overlap and attached-strip paths first. Only at a would-skip with one unvalidated, ownership-ambiguous outer card may discovery independently measure a separate ticket. Require a local offer and explicit populated redemption-code label, unique closed source borders, disjoint padding, no competing redemption proof, no primary, grid or other peers. Leave the old card unchanged as an unselected exclusion. Ask about only the ticket's distinct stable ID once. A complete positive response, an identical repeat measurement and policy selection are mandatory. Any failure preserves the earlier layout.

No field changes, extra OCR, manual crop, production writes or save rollout. Use bounded diagnostic flags in the existing private review probe. Check archived Android OCR with a simulated prior, synthetic tilt, overlap, competition and refusal cases, plus the eight existing host layouts, Java 17 tests, debug assemblies, invariants and whitespace. Independent Android evidence remains required. Revert this commit alone to restore revision 8.

## Revision 10 — amount suggestions for gallery review (HIGH, local only)

**Intake and scope.** The user wants measured coupons to reach editable review and save without a manual crop. The CouponTracker team will address the loss of price assistance when a crop contains a multi-line offer or two amounts. Start from local `codex/gemma-layout-performance` at `c11848a904b89a52d868ea60ad9aafb0868aa6a1` after the Vault integration. Reviewers must be able to see a grounded amount suggestion, check the screenshot and make an explicit choice.

**Safety.** Require isolated ownership, the original ink and agreement on the digits at both scales. Preserve adjacent qualifiers and minimum-order terms only when uniquely linked. Withhold incomplete or ambiguous suggestions. Keep the crop spans intact and the reread rejected as evidence, labelled for confirmation. No new model call, automatic save, trusted correction, date or code logic, layout, migration or device change.

**Proof.** Compare five existing layouts on the JVM, using their measured crops and separately labelled recorded OCR inputs. Freeze machine projections before opening simulated answers. Score suggestions separately from prefills. Require measured improvement without new wrong prefills, seven exact simulated reviewed saves, a no-coupon refusal, zero premature writes and stable IDs on replay. Test malformed and conflicting amounts, peers, bounds, reader failure and cancellation. Run Java 17 debug tests, both debug assemblies, candidate invariants and diff checks. See the accompanying knowledge-base incident for limits. Host replay cannot establish live Android accuracy or latency.

**Delivery.** Local commit only. Preserve both branches and closed automatic-save gates. No publication, PR, merge or cleanup requested. Revert this change alone to restore the integrated build if review quality regresses. Live verification and fresh evidence remain separate.

## Revision 10b — merchant fragments in review (HIGH, local only)

The five-layout replay revealed that an accepted logo token or minimum-order word could appear as a complete store. A gallery reviewer needs to see uncertainty before typing a merchant. From local `codex/gemma-layout-performance` at `edeb671afb9805c5fcacb056fadd7a1c8c5dc80f`, the CouponTracker team will change only the review projection and host tests.

Require a unique current owned OCR record and store reading. Clear proven fragments for review and suggest only a unique printed caption on the same header row. Never reconstruct missing spelling, punctuation or separate rows. Preserve raw values, trust, all other fields, storage and automatic-save gates. A placeholder still requires typing.

Compare both development OCR streams on the five recorded layouts. Require no new wrong defaults or suggestions, stable controls, seven exact simulated reviewed saves and stable retries per stream. Check conflicting and missing evidence, Java 17 tests, debug assemblies, candidate invariants and whitespace. Live recognition, timing and phone validation remain separate. Preserve branches. No publication, PR or merge. Revert this local change alone if merchant review regresses.

## Revision 11 — reduce measured layout work (HIGH, local only)

Gallery users wait for measured boundaries and a Gemma decision before seeing an editable coupon. From local `codex/gemma-layout-performance` at `27b22de7b1f8b8520236cbd144cf4fb6daf47788`, the CouponTracker team will reduce redundant pixel work and the single-ID classification request. The device runtime and save paths remain unchanged.

Use exact per-channel upper medians, strict side majorities and identical sample positions. Preserve closure evidence, first failure, foreground exceptions and all geometry and ownership gates. Shorten only the single measured ID prompt. Keep v3 responses, OCR hints, exact IDs, uncertainty and multi-ID behavior. No change to automatic saving.

Check sorted-reference parity, edge and clipping controls, pixel reads, prompt contracts, three paired five-layout host runs and both recorded OCR review streams. Require parity apart from timing. Run Java 17 tests, both debug builds, invariants and whitespace checks. Host timing cannot establish phone latency or model quality. No device, publication, PR or merge in this change. Revert this local commit alone on regression.

## Revision 12 — live Android gallery review probe (HIGH, local test only)

Gallery users need the same five development screenshots checked from input to reviewed storage on Android. Earlier diagnostics stopped after measurement or replayed archived OCR. From local `codex/gemma-layout-performance` at `b881c46cdde70d5b07edb46d4e67e90b59d7ff2b`, the CouponTracker team will add only an opt-in instrumentation method and its private fixture helper. No production, release, save-policy or schema changes.

Require a disposable debug target on user 0, sealed files and model, empty database, pending MediaStore entries and review-only workers. Checkpoint private diagnostic counts and timings before opening any simulated answers or reference geometry. Require one, one, one, zero and four owned reviews respectively with no prior writes. Match crops to references after extraction. Check seven exact simulated reviewed records and duplicate retries while preserving an intervening edit. Record missing results and never fill failed cases. Stop on isolation failure and clean up each pending item.

Run host checks and verify both APKs, disabled gates and signer before handing off to independent testing. Only the designated Tester may run the approved Moto campaign. Simulated choices cannot establish automatic accuracy or fresh holdout performance. No publishing, PR or merge. Revert this test-only change alone on regression. Tester removes the disposable packages after collecting private evidence.

## Revision 13 — Check a separate unresolved area after a reviewed save

**HIGH, local development only.** Base 1c05f8d03396f3c74a3ad0dbab944454ea79f394. R12 left an upload in the queue after a successful gallery save because one separate ambiguous panel had no editable draft. Gallery users need to finish the upload without retrying processing or losing saved edits.

Offer a check only for the current authoritative review session with individually owned committed crops and one unvalidated, disjoint, complete ambiguous card without a crop or fields. Require a readable aligned source, visible highlight and explicit confirmation. Back and cancel do nothing. Recheck the identity and all ownership, state, evidence, counters and lease guards inside the existing rejection transaction. Preserve every saved coupon and the ordinary actions on other uploads. No schema, extraction, worker, cropping, admission or automatic-save changes.

Require Room refusal, replay and edit-preservation tests, queue policy and Compose checks, Java 17 host tests, both debug assemblies and invariants. Tester separately verifies the same sealed five on the disposable build with scripted confirmation limited to the approved area after machine results freeze. No extra inputs or publication. Revert this local change for a regression. Keep existing records and history.

## Revision 14 — Make the single-crop layout contract explicit

**HIGH, local development only.** Base 7c7b171e0a225d788611ab0eabf4cdd164224194. One R13 gallery upload stopped before ownership after native generation completed. Its generic exception left the cause unknown. A user should reach crop review only from an exact, validated classification.

State every mandatory v3 key and type in the single-ID request. Preserve the unchanged ID, uncertain role, visible edge choices, foreground and modal booleans, conditional OCR hint and output restrictions. Preserve the multi-ID request exactly. Distinguish existing schema rejections with bounded reason codes. Keep generated content private, one leased request, safe fallback and every geometry, review and save guard. No change to accepted values, budgets, runtime or automatic saving.

Verify prompt size and meaning, strict parsing and typed refusals through reservation settlement, Java 17 host tests, both debug assemblies and invariants. Tester separately checks the isolated pair on the same five known inputs. No device or publishing by Developer. Revert this local change if it regresses routing. A response length alone cannot identify a failed field.

## Revision 15 — Restore the shared measured layout request

**HIGH, local development only.** Base 0829f9b28d8ab3d74956c4eaa17e39b2f1fc7dc1. R14 phone evidence recorded one invalid edge value and two invalid role types on three known single-crop layouts. Each stopped before gallery review.

Restore the shared single- and multi-crop Gemma request from 27b22de7b1f8b8520236cbd144cf4fb6daf47788, including the conditional OCR hint. Preserve the R11 scan improvements, R13 queue action, R14 typed failures and every ownership, review, retry and automatic-save guard. No parser, runtime or budget changes. Pin exact outputs and verify the original file blob, malformed responses, Java 17 unit suite, both debug assemblies and candidate invariants.

Independent Tester verification on the isolated build remains necessary. No phone or publishing by Developer. Contain any regression by reverting this change alone. A known-input success cannot establish reliable recovery or unseen accuracy.

## Revision 16 — Verify private source identity for a remaining area

**HIGH, local test-first investigation.** Base fb37186eff2c6501e36a527a66d3159579dfbafc. The R15 upload still showed no remaining-area action after the reviewed save. Whether its phone storage used a path alias is unknown.

First test the unchanged Room projection with a real staged source and a direct or aliased private files root. Require the same valid bytes, dimensions and readable canonical file. Only if direct succeeds and the alias fails may the source store verify those two representations of its exact session files. Preserve stored UI identities and transaction checks. Reject unexpected paths, child links and stale or unaligned sources. No extraction, schema, worker, prompt, save or automatic-gate changes.

Verify the synthetic and opt-in existing development image separately, including one successful confirmation, preserved edits, stale refusals and replay. Require Java 17 host tests, both debug assemblies, invariants and whitespace. No device, publication or new isolated APK run. Revert this change alone for a regression. Host proof cannot establish the live failure cause.

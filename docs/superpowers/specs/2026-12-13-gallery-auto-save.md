# Gallery extraction and single-coupon automatic save

Revision 1, December 13, 2026. Owner is the app orchestrator. Product Intake comes from the user's request to fix a silent gallery upload and automatically save the same coupon on their Moto. CRITICAL risk because errors can persist incorrect monetary or redemption information.

## Workflow and outcome

Selecting a screenshot in the gallery should recognize a complete owned coupon, save it once without confirmation when eligible, and show the result in the correct wallet tab. A repeated upload should preserve that record. Unsupported or ambiguous inputs must produce an actionable recovery path and no writes. The user should never have to select an uneditable diagnostic region.

## Evidence and acceptance

On Moto G82, version 1.1.29 candidate-v33 recorded two review candidates and zero saves for a single complete offer between partial cards. One crop contained only action controls. The complete crop failed primary ownership and the home count still included both. Test with the same locally held original. Verify Leaf, the complete wireless earphones offer with original price ₹3999 and sale price ₹899, exact printed code, and EXIF-relative expiry October 7, 2025. Check the expired wallet, initial and settled database rows, stage evidence, no manual save and idempotent repeat. Cross-card, stale, ambiguous, unsupported and missing-evidence cases stay closed. Test with Java 17 unit suite, debug assembly, candidate invariants and diff checks. Verify package and APK identity before and after Moto testing.

## Scope and containment

1. Repair generic crop evidence, ownership and recovery presentation independently. No brand rules, fixed screenshot coordinates, speculative price corrections, new model management, deletion, or weakening of write guards.
2. Separately qualify single coupon automatic save for eligible gallery input. Require independent corpus and device evidence, accepted bundle, owned crop and exact field provenance, explicit eligibility, transactional idempotency and independent verification. Retain review-only on unqualified paths. No blanket rollout or multi-save change.

Local debug build and device test only. Return to review-only or reinstall the prior matching APK without clearing data if regression occurs. Preserve uncommitted work and branches. No public shipment, publication, PR, CI change, merge, or cleanup authorized. Repository chetank2/coupontracker, remote origin. Base codex/hybrid-main-app at 1eeab1f7f38c915d4a55e516c20657d161a94e5f. Working branch codex/gallery-auto-save. Local spec revision 1 intended for docs/superpowers/specs/2026-12-13-gallery-auto-save.md. Open evidence question is which exact automatic save cohort satisfies the architecture contract.

## Revision 2, December 13, 2026

The user requested direct correction on Check coupon with editable store, description, expiry date and redeem code. Remove the Needs review screens and intermediate review actions from the upload flow. This supersedes the previous review-only UX. The user also specified the physical phone for remaining device tests. The risk, owner, local-only publication policy and rollback in revision 1 continue to apply.

Continue on codex/gallery-auto-save from 6feff66d22eead659af31c9debab8379e448aa49. One owner coordinates intake, verification, transactional authority and presentation because the same session must have exactly one outcome. The built-in review status can remain a durable internal safeguard. Navigate directly to the editable Check coupon form, showing only supported values and offering inline corrections and recovery for missing or unsafe fields. Show a clear saved state with optional edits to the linked record. No mandatory edit, crop, review or Save action on eligible uploads. Keep safely isolated options for genuine multiple coupons. Reuse existing editing and date controls. Prevent stale or partial work from replacing a user edit.

For this local Moto build, qualify one isolated complete card from a fresh gallery image using exact crop-owned merchant, description, present code and supported expiry. Require measured ownership, an unambiguous validated current evidence bundle, guarded transactional idempotency and no unsupported model inference. Reject conflicting identities or collisions instead of merging unrelated offers. Preserve duplicate replays including across app updates. Keep release, unrelated channels, shadow and multiple automatic saves disabled. Implement as a default-off controlled debug option, independently verify the closed build on Moto with five reference cases and the original before enabling it. Recheck the activated build, gallery import without Save, all four field values, expiry and visibility, repeat upload, safe negatives and preservation on the same phone. No new public CI, PR, reviewer, post-merge or cleanup action applies.

### Explicit date corrections

Only a confirmed date-picker change followed by an explicit save can replace
or add a draft expiry. Bind the choice to the current session, candidate,
layout revision and submitted instant, and record USER evidence. Keeping
the same local calendar day preserves the original exact time. Automatic
saving still requires a supported crop expiry.

## Revision 3, December 14, 2026

The current user requests one combined local debug build and five real
Gallery uploads on a disposable emulator. The user should never need to
select or draw a crop. Keep automatic measured cropping. Open the first
editable coupon in Check coupon, with inline switching if more qualify.
When none qualifies, offer a separate manual entry and preserve the
failed upload for retry. Never populate manual entry from unsafe evidence.

The app orchestrator owns this critical-risk integration on
codex/gallery-harness-flow from 2dcfaef5b with the gallery changes from
fcf93df3a. Revision 5 of the shared harness governs disputed amounts.
Retain raw OCR, independent merchant corroboration, and blank editable
fields with suggestions requiring explicit confirmation. This supersedes
revision 1's expectations of automatic acceptance of corroborated prices.
Keep automatic saves off. The earlier Moto requirement for qualifying any
future automatic rollout remains. No phone, remote delivery, trust changes,
new schema or model-specific work.

Verify the actual form and Room workflow on the same five screenshots.
Separate simulated user input from machine output. Verify a successful
save, subsequent user edit and unchanged same-byte replay for eligible rows.
An ineligible image must make no write. Cover stale evidence, collisions,
mixed crops, inline selection and no mandatory crop navigation. Revert the
integration commit to roll back. Both source branches stay intact.

When restoring a legacy crop destination, retain the typed route and
open Check coupon for its existing session. Never request a rectangle,
submit a crop, initiate another upload or save from route restoration.

## Revision 4, December 14, 2026

The user requests a real Moto vision test on the same five screenshots
and automatic isolation recovery without a crop interaction. This replaces
the emulator-only limit for that test. The app orchestrator owns this
critical-risk local change on codex/gallery-harness-flow from 779d432bf.

When the hybrid detector returns measurements with zero selectable coupons
in review-only mode, run the existing independent proposal and vision
path on the same source. Allow at most one image request per layout revision.
A positive complete visual decision must have independent local offer and
closed boundary evidence. Rough hints require fresh pixel refinement and
the existing merge guards. Preserve the original unresolved result when
proof fails. A usable or mixed layout must keep its original route. No
crop prompts, automatic saves, field authority changes or schema changes.

Test admission, mixed layouts, failed and denied vision, rejected geometry
and previous extraction invariants. Use the installed private model for
five verified inputs on the Moto, with isolated test settings and no
production session or Coupon writes. Distinguish actual fallback from a
diagnostic vision request on each already resolved input. Report measured
and crop-ready regions independently of extraction or saving. Restore
original APKs and preserve the model and data. No publication. Revert the
scoped change to roll back.

## Revision 5, December 14, 2026

The user requested generic automatic isolation and asked why a four-offer
grid failed. The app orchestrator owns this critical local-only change on
codex/gallery-harness-flow from ad5143aea. Keep revision 4's safety gates.

When every hybrid measurement is an unowned card, independently scan the
original pixels for closed cells before the general proposal search.
Require a one-to-one match, shared OCR evidence, row and column peers and
a local offer on every tile. Otherwise keep the general search. Only fresh
measurements may proceed to the existing one-shot adjudication, ownership
and full-resolution checks. No crop UI, field, wallet or save changes.

Exercise the affected grid, comparison grids, mixed input, negative form
and adverse decisions. Separate simulated role replay from phone proof.
PhoneVisionIsolationTest#single requires singleVisionIsolation=true and a
manifest with exactly one verified image digest. Use isolated settings,
one health check and at most one normal recovery request. Omit additional
diagnostic inference and retries. Record submission count, output boxes,
closure, selection, rejection and crop viability without coupon text.
The five-input probe keeps its original opt-in and five-digest requirement.
Restore the test environment as in revision 4. Revert this scoped commit
for rollback. No publication or production promotion.

## Revision 6, December 14, 2026

The user wants to save each coupon from one gallery screenshot without
drawing boxes, leaving ambiguous characters for explicit review. The app
orchestrator owns this high-risk local debug change on
codex/gallery-harness-flow from c33106f32.

Keep each verified crop in its own Check coupon form. After a confirmed
save, advance to the next editable peer from the committed session.
Never copy a draft, code choice or expiry across coupons. End review only
after the final eligible peer and recognize a fully saved group on replay.
Preserve the single-coupon path, automatic-save gates and rejection rules.

On an isolated emulator exercise the four-offer grid with the measured
phone decisions replayed at the model boundary. Distinguish machine fields
from simulated answers and exercise both ambiguous character choices.
Check zero initial writes, distinct crops and records, each explicit save,
edit and replay without overwrite or duplication. Cover failed save, stale
selection, invalid geometry, missing evidence and single-card controls.
No retained data, live phone writes, production rollout or publication.
Revert the scoped commit for rollback.

Review amendment. A single deterministic crop reading can still contain
look-alike code characters and the parser can disagree on currency.
Require confirmation of ambiguous mixed codes, keeping only verbatim
readings. Leave disputed bare amounts blank for typing. A standalone
merchant caption immediately before the matched offer may supply the
case of the same merchant, labelled for checking. Use only current
candidate evidence. Do not rewrite stored OCR or alter save authority.

## Revision 7, December 14, 2026

The user wants faster visual isolation without manual cropping. For a
gallery grid the Moto spent 110,494 ms on one measured layout request.
The app orchestrator owns this high-risk local debug change on
codex/gallery-harness-flow from bd7df5ae3. Revert the scoped change for
rollback. No publication or release.

Send the measured IDs once with one row template. Read version 4 rows
as ID, offer role, visible edges, foreground and modal. Reject the entire
answer for missing, extra, duplicate, malformed or unknown entries. Keep
the montage, controlled inference, one admission, budgets, local evidence,
ownership checks, field review and save gates unchanged.

Compare prompt and response sizes on one, four and twelve synthetic
proposals and exercise malformed, partial and negative responses. Repeat
the revision 5 single-image D027 check with the same verified model on
the Moto. Require four equivalent isolated crops and model time below
110,494 ms. Report whole-probe time separately. Smaller payloads alone
do not prove lower latency. Keep revision 6 reviewed saves as a separate
replay control.

## Revision 8, December 14, 2026

Revision 7 lost all four D027 decisions on the Moto. The user still
needs fast, reliable isolation for the reviewed gallery flow. The app
orchestrator owns this high-risk local debug change on
codex/gallery-harness-flow from 53859cb52. No publication or release.

Restore the per-ID version 3 prompt, parser, diagnostics, tests and
invariant. Try one reduction of explanatory text only. Preserve all
decision keys, the local evidence, independent edge assessment, SCREEN
context, negative and unknown roles, foreground and modal judgments.
Keep existing timeouts, budgets, image size, ownership, fields, review
and write policy. No output repair or retry.

Check one, four and twelve prompt lengths and the restored negative
controls. Use the revision 5 single D027 Moto procedure once. Keep the
shorter prose only for a valid response with four identical owned
crops and model time below 110,494 ms. Otherwise roll back to the
exact measured-layout source from bd7df5ae3 and record both results.

Decision. Keep the shorter v3 prose. The v4 phone check produced invalid
framing and zero usable crops. The single v3 candidate check preserved
four identical disjoint crops in one request with 89,460 ms model time
and 125,558 ms for the whole probe. This is a single comparison only.

## Revision 9, December 14, 2026

Gallery users need disputed prices and codes from isolated coupons without
recropping. The app orchestrator owns this high-risk local debug change on
codex/gallery-harness-flow from a938c33dc. No publication or release.

Measure the owned crop only. Require source evidence for each reading,
keep values for explicit review and preserve ambiguity. Never infer money
from parser guesses or synthesize a redeem code. Preserve isolation,
ownership, accepted readings, model policy and all write gates. Check the
four-card input, both code choices, negative controls, zero writes before
review, four reviewed saves and intact edits on replay. Distinguish confirmed
readings from typed corrections. Revert the scoped commit for rollback.

## Revision 10, December 14, 2026

Reduce time to review a fully measured grid without asking the user to
crop. The app orchestrator owns this high-risk local debug change on
codex/gallery-harness-flow from 243e23941. No publication or rollout.

Only a new Gallery review-only session can opt in. Exclude automatic
attempts even on rollback. Keep the primary measurements unowned. Require
the revision 5 independent grid, a separate offer, code token and later
redemption action on every measured cell, the existing role, selection
and ownership checks and full-resolution closure of every cell. Fall
back to normal one-shot vision if any proof fails. Never reinterpret
a failed vision request as acceptance.

For isolated review cells with grounded fields and no expiry evidence,
leave expiry unknown instead of asking the model solely about missing
expiry. Keep the verifier for other uncertainty. Preserve lookalike
review, crop identity and all save gates.

Use D027 only and synthetic controls. Exercise real workers on the
disposable emulator with both simulated code choices. Verify no
inference, zero initial writes, four confirmed records, edit and replay.
On the Moto, run the separate gridVisionIsolation probe once, on the
hash-checked input, with neither health check nor wallet access. Time
layout and isolated JPEG crop analysis separately. Restore test packages.
Revert this scoped commit for rollback.

## Revision 11, December 14, 2026

Exercise five other Gallery screenshots through reviewed save on the
Moto. The app orchestrator owns this high-risk device check on
codex/gallery-harness-flow from 632f38fa7. Use the existing sealed five
only, an empty isolated debug package for user 0 and an independent
test provider. Keep the installed wallet, model and other profiles
outside the test. No runtime change, automatic save or publication.

Simulate a reviewer choosing an observed option for a disputed blank
code only when exactly one distinct reading matches the sealed digest.
Preserve typed absence and never supply reference text. Check fields and
crop before saving, after database readback and after replay with an edit.
Report ordinary pre-save mismatches, continue only with zero new rows,
and fail the run for any mismatch. Abort on unexpected writes or failed
safety checks. Remove the isolated test packages after verification.
Revert this test commit for rollback.

An independent reviewer can explicitly confirm that no code is visible
with reviewerNotVisibleSha256 for the reviewed image. Require the same
sealed image digest, one validated crop, an empty expected and draft
code, an unreadable code state and no positive or proposed code.
A missing or mismatched confirmation must fail this case without a save.
Verify null code and NOT_VISIBLE on both readback and replay.

## Revision 12, December 14, 2026

The user's Ticket Wallet references 03 and 14 define the uploaded coupon
review and reading screens. Keep processing on the existing session. Show
indeterminate progress and offer Back to Vault with queue guidance once a
session exists. Open the light review form with the selected source above
Store, Offer, Redeem code and Expiry date. Keep Save coupon pinned, field
corrections and absence options accessible, and optional category under
More options. Follow the user's amendment to show a single short hint
inside the label of an uncertain field, without a badge or separate
explanation. Retain actionable OCR choices and explicit no-code controls.
Restore Vault status-bar contrast when leaving the light task.

Fit the whole screenshot by default. Allow switching to a scrollable
width view focused on the selected coupon and opening the full-screen
viewer. Keep the highlight aligned, retain the existing fallback image
and preserve edits when closing the viewer. Preview changes never change
crop ownership or the image submitted for saving. No extraction, session,
automatic save, database or manual-entry policy changes.

Local UI work on codex/gallery-harness-flow from 7bb2dc9b3. Verify date
display, selected bounds, debug builds, unit tests, candidate invariants
and an emulator upload including fit, expand, return and editing. Revert
this UI change for rollback. No publication or device deployment implied.

## Revision 13, December 14, 2026

The user wants suggested redeem codes in the field with confirm and
dismiss controls, without separate chips or radio buttons. Keep the
suggestion separate from the accepted draft for the current session,
candidate and review evidence. Cycle through distinct alternatives in
their existing order. Confirm accepts only the displayed reading. Editing
takes precedence. Dismiss clears the field for typing and never implies
absence. While pending, block Save in both the button and handler. If
Save is tapped with an unknown blank code, request an explicit absence
choice or cancel. Existing absence evidence and save errors remain valid.

Remove the diagnostic clipboard action from the shared form, preserving
category, image and manual URL options. Hide More options when empty.
No settings, extraction, eligibility, storage or automatic save changes.

Local UI work on codex/gallery-harness-flow at 2c10ac22e. Check long
alternatives, correction, dismissal, absence, candidate changes, form
options and saved-state guards. Revert the UI commit to roll back.

## Revision 14, December 14, 2026

The user wants all processing and actionable uploads in Vault’s In queue
tab without the attention banner. Combine the two existing authoritative
session streams. Use the newest visible session per content hash and use
session ID when no hash exists. The same list determines the tab count,
heading and cards. A review that becomes saved drops out. Search returns
to its original tab. Startup notices keep their priority and dismissal
rules. Recovery of selected verification work follows live sessions
independently of which upload wins display deduplication.

Verify zero live and three actionable uploads, live-only and mixed
lists, duplicates, hidden sessions, review and retry controls, and
notice dismissal. No changes to storage, extraction, save policy or
deep links. Local UI work on codex/gallery-harness-flow from 0d88a9908.
Revert this UI commit to restore the previous presentation.

## Maintenance addendum, December 14, 2026

The repository cleanup request covers the README, one byte-identical
archived training guide and two unused Android wrappers. The README
should describe the current queue, four-field review, optional local
models, native prerequisites and debug-only gallery save experiment.
Keep the active OCR and native inference paths, public interfaces,
fixtures, models and all user data unchanged. Verify references,
archive identity, documentation links, unit tests, both debug builds and
invariants. Local work on codex/gallery-harness-flow at 18504e236.
Revert this maintenance commit to restore the old files.

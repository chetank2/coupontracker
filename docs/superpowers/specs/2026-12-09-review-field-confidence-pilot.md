# Review field confidence pilot (Android review form)

Owner: CouponTracker orchestrator
Date: 2026-12-09
Revision: 1

## Product Intake

Product Intake provenance: the orchestrator relayed the user's pasted "field
confidence" plan on 2026-12-09 and the follow-up "do codex tasks also". Task 1
(read-only decision report) is
`.claude/local-evidence/review-pilot-2026-12-09/PACKET.md` with fixtures in the
same folder. Base decision by the user: "Snapshot the uncommitted work"
(branch `claude/review-pilot-android`, base `0225ca6f7`).

User problem: a coupon whose crop was isolated and owned correctly is still
blocked from saving when one field is uncertain (for example a redeem code that
ML Kit reads as `...GZGEZF7...` and Tesseract reads as `...GZGE7F7...`). The
review form shows the accepted fields, but it does not say which field is
uncertain, does not show the competing readings, and silently fails an
untouched expiry on save.

User-visible outcome: in the existing review form each of store, description,
expiry and redeem code carries a text label with a colour:
"Strong match" (green), "Check this" (orange/amber), "Couldn't read" (red).
The owned coupon crop is shown beside every field that is not a strong match.
For a disputed code the OCR readings are offered as choices with none
preselected; the user can choose one or type the value, then must tap Save.
Saving stores exactly what the user confirmed. Opening, editing or leaving the
draft never creates a Coupon.

Primary user/workflow: upload or capture a screenshot -> candidate processing
-> review form (`CouponFormScreen`, candidate stage REVIEW) -> explicit Save.

Severity or business value: HIGH. Success measure: the number of blocked,
reviewable coupons that users save correctly after review, reported apart from
automatic exactness.

User story: as a coupon holder, when the app is unsure about one field, I see
which field, I see the coupon crop next to it, I pick or type the right value,
and I save the coupon with the other fields left as the app read them.

## Scope

In scope:

1. A pure domain derivation from persisted candidate field evidence to a
   per-field label {STRONG_MATCH, CHECK_THIS, COULDNT_READ} for STORE, OFFER
   (description), EXPIRY and CODE, plus a code class {VALUE, DISPUTED
   (alternatives), HIDDEN_NOT_VISIBLE, CONFIRMED_NO_CODE, UNREADABLE}.
2. Exposing those labels and the crop-OCR code readings (existing REJECTED
   `OCR_PRIMARY` / `OCR_ALTERNATE` CODE evidence rows) through the existing
   presentation adapter to the existing form.
3. Form UI: label text + colour chip per field, owned crop beside uncertain
   fields, code alternative chips with none preselected, free text, explicit
   Save (existing button).
4. Preserving the exact persisted expiry instant when the user does not change
   the expiry date (the date-only text field currently re-parses it to
   midnight, which fails the exact-ms crop-support gate).
5. A test proving that re-uploading identical bytes after a reviewed save
   reopens the saved session and writes nothing.

Non-goals:

- Saving a user-corrected expiry date (separate follow-up; the gate at
  `ResolveCandidateReviewUseCase.kt:81` and
  `CandidateReviewSaveEligibilityPolicy.kt:87` stays as is).
- Any change to OCR engines, thresholds, code reconciliation, VLM prompts,
  candidate admission, crop geometry, automatic-save gates, rollout modes.
- Room schema or migration changes; new evidence columns; engine-identity
  persistence; field bounds highlighting inside the crop.
- Offering rejected store/description readings as choices (code only).
- Changing `saveOrMergeCoupon` dedup/merge behaviour for a re-screenshot of the
  same coupon (different bytes); see Open questions.
- Headless/prototype pipeline; ManualEntryScreen behaviour.
- Publication, PR, merge, branch cleanup.

Impacted surfaces: `domain/usecase` (new pure policy), `ui/intake/IntakePresentationAdapter`,
`ui/viewmodel/CouponFormViewModel`, `ui/screen/CouponFormScreen`,
`ui/components/UnifiedCouponForm` (optional slots, defaults unchanged).

UX states (review stage only):

| Field state | Label | Prefill | Crop beside field | Extra control |
|---|---|---|---|---|
| one unconflicted accepted crop-OCR value | Strong match (green) | value | no | none |
| no accepted value, but a rejected crop-OCR reading or a typed review reason | Check this (orange) | empty | yes | code: reading chips, none selected |
| no reading at all | Couldn't read (red) | empty | yes | code: existing absence radios |
| code: accepted "no code needed" | Strong match (green) "No code needed" | absence radio preselected | no | radios |
| code: accepted VLM "not visible" | Strong match (green) "Code not visible" | absence radio preselected | no | radios |
| code: OCR readings present (even with an absence row) | Check this | empty, nothing preselected | yes | chips |

Colour is never the only signal: the label text is always shown.

Data or architecture impact: no schema change. Labels are derived on read
from `coupon_candidate_field_evidence`. Saved Coupon rows and USER evidence
rows keep their existing shape. The reviewed save keeps every existing guard
(`CandidateReviewSaveEligibilityPolicy`, `CommitProcessingCandidateUseCase`
compare-and-set claim, repository field-preservation check).

Extraction contract position: a reviewed save consumes extraction-derived
fields, so the product-owned manual create/edit exemption does NOT apply. The
applicable rule is "Review-only paths resolve through explicit user action"
(extraction-architecture-contract.md, Rollout And Automatic Save) together
with the full Authoritative Mutation Proof, which the existing review commit
already enforces. User-chosen and user-typed values are recorded as USER
evidence; no OCR reading is ever promoted to ACCEPTED by this change.

Evidence/analytics needed: per reviewed candidate, the persisted OCR rows,
USER rows, candidate status and `bundleValidationReason`, Coupon row deltas.
No OCR text in telemetry.

## Acceptance

Acceptance criteria:

1. A field can be labelled Check this or Couldn't read while the other three
   stay prefilled and labelled Strong match (pure derivation test + presentation
   test + device D002).
2. A disputed code shows every distinct crop-OCR reading in neutral
   (lexicographic) order, with no reading and no absence preselected.
3. Hidden code (VLM NOT_VISIBLE), confirmed no-code (NO_CODE_NEEDED) and
   unreadable code (no reading, UNKNOWN) map to three distinct code classes.
4. Choosing a reading fills the code field with that exact string; the saved
   Coupon `redeemCode` equals the confirmed string byte for byte
   (D002: `BBNOWCRED3-GZGE7F7BAHEXFY`).
5. Opening the review draft, editing any field, choosing/clearing a reading,
   choosing an absence, pressing Back, and clearing the ViewModel create zero
   Coupon rows and leave the candidate REVIEW_REQUIRED.
6. An untouched prefilled expiry saves with the exact persisted instant; an
   edited expiry is still blocked with the existing message.
7. Saving the same candidate twice yields one Coupon; re-uploading identical
   bytes after the save reopens the saved session and writes nothing.
8. Automatic-save gates stay closed; no OCR threshold, admission or schema
   change.

Acceptance tests: JVM unit tests listed in the implementation packet
(`.claude/local-evidence/review-pilot-2026-12-09/IMPLEMENTATION-PACKET.md`
section 6) plus the device scenario plan on the Moto g82 (section 7).

Risk class: HIGH.
Risk rationale: the change sits on the user-confirmed save path for
extraction-derived Coupons and alters what the review form preselects.

Release target: local commits on `claude/review-pilot-android` only.
Rollout or release plan: none beyond local commits; device proof on the
user's phone only with explicit user approval (see Open questions).
Rollback or containment: revert the task commits (no schema, no data
migration). Labels are derived on read, so a revert leaves no residue.

## Delivery

Persisted spec path and revision:
`docs/superpowers/specs/2026-12-09-review-field-confidence-pilot.md`, revision 1.
Repository and remote: local repository only; no remote action.
Starting branch and exact base SHA: `claude/review-pilot-android` at
`0225ca6f718ce1285cec9e573b3a17c572a5b056` (worktree
`/private/tmp/ct-review-pilot-android`).
Working branch and target base branch: `claude/review-pilot-android`; no
target base (no PR).
Publication requested: NO.
Publication authorization state/source/exact scope: none.
PR title/body/draft state/labels/linked issue: not applicable.
Required CI checks and policy source: not applicable (local); local checks per
`docs/agents/testing-acceptance-contract.md`.
Required reviewers/code owners and review policy: not applicable.
Merge method and eligibility: not applicable.
Merge authorization state/source/exact scope: none.
Post-merge verification owner/plan: not applicable.
Branch cleanup: PRESERVE.

## Open questions

1. Device proof: the phone has `com.example.coupontracker` (debuggable,
   installed 2026-08-08, last updated 2026-11-24) that may hold real coupons.
   This build has no separate debug applicationId, and it raises the Room
   database to version 23. Installing it over the existing app migrates the
   user's database one way. The user must approve one option before any device
   install (see the implementation packet, section 7).
2. A re-screenshot of the same coupon (different bytes) after a reviewed save
   is merged into the existing Coupon by `saveOrMergeCoupon`, which replaces
   its fields and `createdAt`. No duplicate row is created, but the row is
   rewritten. Changing that is a repository-wide dedup decision for the user.

Bounded assumptions for non-material gaps:
- "Orange" uses the existing theme `BrandColors.Warning` (amber) token; no new
  palette colour.
- Alternatives are shown without engine names, ordered lexicographically.
- A single unconfirmed code reading is shown as a one-choice DISPUTED class.

Materially missing intake that blocks work: none for local commits.

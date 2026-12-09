# Review field confidence pilot (Android review form)

Date: 2026-12-09.

Spec: `docs/superpowers/specs/2026-12-09-review-field-confidence-pilot.md`
(revision 1, risk HIGH). Branch `claude/review-pilot-android`, base
`0225ca6f7` (snapshot of the primary worktree's uncommitted review-path state).

## What changed

- `domain/usecase/CandidateFieldReviewPolicy.kt` (new, pure): derives a label
  per field and a code class from one candidate's persisted
  `coupon_candidate_field_evidence` rows. `unconflictedOcrValue` and
  `acceptedAbsence` moved here verbatim from `IntakePresentationAdapter` as
  public extensions (the adapter keeps the literal
  `candidateEvidence.unconflictedOcrValue("STORE"/"OFFER")` calls that
  `scripts/check_candidate_pipeline_invariants.py` greps for).
- `ui/intake/IntakePresentationAdapter.kt`: `PersistedCandidatePresentation`
  gains `reviewFields` (only for selectable candidates); the prefilled
  `codeState` follows the code class.
- `ui/viewmodel/CouponFormViewModel.kt`: `preserveUneditedExpiryInstant`
  (C2); `reviewFields` and `selectedCodeAlternative` UI state,
  `initialReviewCodeAbsence`, reducer `withSelectedCodeAlternative`, VM method
  `selectReviewCodeAlternative` (C3).
- `ui/screen/CandidateFieldReviewRow.kt` (new), `ui/screen/CouponFormScreen.kt`,
  `ui/components/UnifiedCouponForm.kt` (optional per-field slots, default
  null; `ManualEntryScreen` unchanged).

## Label rules

Input: all evidence rows of one candidate with status ACCEPTED or REJECTED.

| Field | STRONG_MATCH | CHECK_THIS | COULDNT_READ |
|---|---|---|---|
| STORE / OFFER | one unconflicted ACCEPTED `source=OCR` value (prefilled) | no prefill and any REJECTED row with an OCR value, a `CONFLICTING_OCR_PROPOSALS` reason, or a typed reason other than `NOT_SUPPORTED_BY_CROP` / `BLANK_OR_UNSUPPORTED` | otherwise |
| EXPIRY | as above, or accepted `VLM_VISUAL_STATE` NOT_VISIBLE (prefill null, `expiryNotVisible`) | as above (catches `RELATIVE_EXPIRY_TIMESTAMP_WEAK`, `EXPIRY_SIGNALS_CONFLICT`, `ABSOLUTE_EXPIRY_PARSE_FAILED`, `RELATIVE_HOURS_UNSUPPORTED`) | otherwise |
| CODE | Value, ConfirmedNoCode, HiddenNotVisible | Disputed | Unreadable |

Code class precedence (top wins):

1. `Value` - unconflicted ACCEPTED OCR code.
2. `Disputed(alternatives)` - REJECTED `source=OCR` CODE rows with
   `extractionStrategy` `OCR_PRIMARY`/`OCR_ALTERNATE`, a non-blank value and
   reason not `TRUNCATED_PAGE_READ`. Exact strings, de-duplicated (sources
   merged), sorted lexicographically, no engine names. Precedes absences:
   readings plus an absence row is a contradiction, so nothing is preselected.
3. `ConfirmedNoCode` - accepted NO_CODE_NEEDED from VLM or OCR.
4. `HiddenNotVisible` - accepted NOT_VISIBLE from `VLM_VISUAL_STATE` only.
5. `Unreadable`.

VLM text (`VLM_*` sources or `VLM_SPAN_ROLE` strategy), parser rows and
ACCEPTED-but-conflicted rows never become alternatives: a model cannot author
a code.

## Why no schema change

The readings already persist as REJECTED CODE rows; engine identity is
implicit in `extractionStrategy` and is not needed because alternatives are
shown neutrally. The commit supersedes only ACCEPTED rows, so the REJECTED
readings remain after a reviewed save and the chosen reading is provable by
matching the USER CODE row to them. No Room migration; labels are derived on
read, so a revert leaves no residue.

## Why the manual exemption does not apply

A reviewed save consumes extraction-derived fields. The applicable rule is
"review-only paths resolve through explicit user action" plus the full
Authoritative Mutation Proof, which `ResolveCandidateReviewUseCase` and
`CommitProcessingCandidateUseCase` already enforce (eligibility policy twice,
CAS claim, field-preservation check). No OCR reading is promoted to ACCEPTED;
user choices are USER evidence. Automatic-save gates are untouched.

## Postmortem: untouched expiry could never be saved (C2)

Incident/failure: every reviewed save with an untouched supported expiry
returned `Invalid(EXPIRY_NOT_CROP_SUPPORTED)`; the only way through was
clearing the expiry.

First loss: `CouponFormScreen` formats the prefilled expiry as `MM/dd/yyyy`
and re-parses it on Save to local midnight.

Root cause: date-only form field vs the exact-ms crop-support gate
(`ResolveCandidateReviewUseCase` `expirySupportedByCropOcr`, repeated in the
commit). Persisted instants are never local midnight: relative expiry keeps
capture time of day and short dates are end of day minus 1 ms.

Why previous process missed it: use-case tests pass a `Date` straight to
`accept`; no test ran the form's format/parse round-trip.

Prevention added: `preserveUneditedExpiryInstant` keeps the persisted instant
when the submitted date is the same local calendar day (review branch only);
`ReviewedExpiryInstantTest` plus a Room use-case test that pins the gate (exact
instant saves; re-parsed midnight is blocked with zero writes).

Remaining prevention gap: no JVM Compose test of the screen's parse path; the
edit-existing-coupon path still drops time of day; a time-zone change between
extraction and review can shift the local day (then the gate blocks as before).

How good it is: narrow and correct for "unchanged date"; it does not implement
user-corrected expiry (a different date is still blocked by the unchanged gate).

## Replay (R4) decision

- Same candidate saved twice: `accept` short-circuits on `selectedCouponId`,
  the commit re-checks inside the transaction and claims with CAS (existing
  tests `repeated user confirmation commits exactly once`, `concurrent accept
  and reject have one accept winner and one coupon`).
- Identical bytes re-uploaded after the save:
  `CouponProcessingSessionDao.insertOrReuseUnresolved` reuses the latest
  COMPLETED authoritative session whose candidates point at existing Coupons.
  Already covered at the base by
  `CandidateSessionRevisionDaoTest.savedScreenshotReplayReusesSessionUntilCouponIsDeleted`
  (added by the snapshot commit), so the planned C4 test commit was not made.
- Re-screenshot of the same coupon (different bytes): new session; the second
  reviewed save goes through `saveOrMergeCoupon`, which finds the existing row
  and rewrites it (no duplicate, but overwritten). Open user decision; not
  changed here.

## Device approval gate

This build has no separate debug applicationId and raises Room to version 23.
Installing over the user's `com.example.coupontracker` migrates the database
one way. Back up first (`run-as ... tar c databases files shared_prefs`), use
`adb install -r` only, never uninstall or `pm clear`. Reviewed test saves land
in the user's real list.

## Follow-ups

- User-corrected expiry save (separate gate change).
- Re-screenshot merge/overwrite policy in `saveOrMergeCoupon`.
- Optional persisted bounds for `OCR_ALTERNATE` readings to highlight the code
  inside the crop.
- Device proof of labels and chips on the Moto g82 (Tester, after approval).

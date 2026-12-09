# Candidate expiry review evidence postmortem

## Incident

Moto session `b4a34cdd` contained a user-confirmed, complete CARD with validated
boundary and unambiguous ownership. Crop OCR and field Gemma completed, but the
visible `expires in 01 hour` signal correctly resolved to the typed diagnostic
`RELATIVE_HOURS_UNSUPPORTED`. The worker immediately returned through a special
expiry branch, persisting only `RAW_CROP_OCR` as observed diagnostics. The
candidate wrote no Coupon, but its review screen had no supported fields or
saveable draft.

## First loss

The first loss was worker evidence settlement, not cropping, OCR, Gemma,
expiry parsing, validation, or repository persistence. The expiry diagnostic
was treated as a candidate-wide terminal branch before normal field and visual
evidence were built and retained.

## Correction

- `buildEvidence` accepts the existing typed expiry review reason. It converts
  any expiry role proposal to non-accepted OCR evidence and retains only its
  candidate-owned span IDs. If no expiry role exists, it creates the same typed
  rejected evidence from bounded crop expiry spans.
- Candidate verification no longer returns before normal evidence construction
  and review-only bundle settlement. Date remains null and auto-save eligibility
  remains false.
- Review presentation recognizes accepted VLM `CODE=NOT_VISIBLE`, while its
  authority guard rejects OCR-sourced or rejected absence evidence.

This is generic field-level degradation: one unresolved field no longer erases
independently supported candidate evidence. No coupon value, merchant, layout,
or crop coordinate is hardcoded.

## Follow-up production-path loss

The initial regression supplied a visual `Verified` result directly to the
worker. A production-path regression that called
`CandidateCropExtractionService.analyze` found a second loss: the service
converted any field-level expiry review reason into candidate-wide
`CandidateVisualVerification.ReviewRequired`. The visual evidence mapper then
correctly rejected the entire visual state, including an independently grounded
`CODE=NOT_VISIBLE` result.

The analyzer now leaves a successful visual verification intact when only
expiry authority is unresolved. A typed expiry diagnostic also suppresses the
generic alternate-expiry OCR retry, because that retry cannot repair unsupported
relative hours or weak screenshot timestamps. Actual visual contradictions,
missing visually claimed fields without a typed expiry diagnostic, and role
ownership conflicts continue to produce candidate-wide review.

The same separation applies after the one bounded alternate OCR pass. If that
pass discovers relative hours or relative days without a reliable timestamp,
its typed diagnostic and alternate span IDs remain field-level evidence. The
analyzer uses `VISIBLE_EXPIRY_OCR_MISSING_AFTER_ALTERNATE_PASS` only when the
alternate pass found neither an accepted date nor a typed expiry diagnostic.
An actual visual `ReviewRequired` result is never promoted to `Verified`.

## Safety and quality

Exact text still comes only from candidate crop OCR. The rejected expiry row
cannot authorize a date. VLM supplies only an accepted visual state, never an
exact code. Review context still requires a current complete owned crop,
accepted boundary evidence, and accepted nonblank raw crop OCR. Final save
re-runs the existing review and commit gates. `AUTHORITATIVE_REVIEW_ONLY`
continues to write zero Coupons automatically.

Focused tests cover typed rejected expiry span ownership, preservation of
normal worker evidence and zero writes, selectable review with a null expiry,
accepted visual `NOT_VISIBLE`, and rejection of OCR/rejected absence authority.
The worker regression now uses the real analyzer for both relative hours and
relative days with a low-confidence import timestamp, proving the persisted
typed reasons `RELATIVE_HOURS_UNSUPPORTED` and
`RELATIVE_EXPIRY_TIMESTAMP_WEAK` when expiry appears in either primary or
alternate crop OCR through the same production path.
Remaining risk is exact-APK Moto replay through visible review and explicit
user save.

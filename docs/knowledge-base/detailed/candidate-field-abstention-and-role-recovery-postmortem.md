# Candidate field abstention and role recovery

## Failures

The device corpus exposed two crop-field problems:

1. Field Gemma layout abstention, a positively partial crop, and positive
   multi-card contamination all collapsed into one generic contradiction.
2. When every deterministic offer proposal included the exact redeem code, a
   later valid Gemma mapping to disjoint candidate-local OCR span IDs was
   prevented from repairing the offer/code roles.

Both behaviors safely prevented saving, but they made clean candidates
unnecessarily unrecoverable.

## Corrections

Crop layout results now preserve separate typed review reasons:

- `MULTI_CARD` is positive contamination.
- `PARTIAL` is positive incompleteness.
- `LOW_CONFIDENCE` is model abstention.

All remain review-only and none establishes ownership. The distinction retains
supported crop OCR for user review and later recovery without treating model
abstention as evidence of contamination.

A valid Gemma role projection may now supersede contaminated deterministic
offer guesses only when the projected offer and code are supported by the same
candidate crop OCR, their span roles are disjoint, and the selected offer does
not contain the code. Unknown, cross-candidate, overlapping, unsupported, or
code-bearing offer mappings remain `OFFER_CODE_ROLE_INSEPARABLE`.

## Authority rule

Gemma classifies semantic roles and visual states. Exact store, offer, code, and
expiry values continue to be reconstructed exclusively from persisted
candidate-crop OCR spans. Boundary, contamination, bundle, review-only, and
save gates are unchanged.

## Remaining risk

The full healthy corpus rerun and explicit reviewed-save device proof remain
required. These changes do not authorize automatic saving and do not change
expiry behavior.

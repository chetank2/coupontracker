# Coupon detector release audit

The offline rerun scored the 41 originals and 38 archived holdouts
(30 real and eight rendered) with the frozen presence-only, screen
veto, and crop verifier candidates. Predictions matched the previous
reports exactly. These images are regression evidence. They have
been inspected in prior rounds and stayed out of training and
calibration.

| Check | Presence-only | Screen veto | Crop verifier |
| --- | ---: | ---: | ---: |
| Original detail panels | 16/17 | 16/17 | 16/17 |
| Complete Flipkart cards | 12/14 | 12/14 | 12/14 |
| Paytm clips located before classification | 6/6 | 6/6 | 6/6 |
| Paytm clips correctly classified | 2/6 | 2/6 | 2/6 |
| Older Amazon Pay clips correctly classified | 4/6 | 4/6 | 4/6 |
| Amazon Pay detail panel | 1/1 | 1/1 | 1/1 |
| Non-coupon screens with proposals | 6/8 | 4/8 | 4/8 |
| Complete predictions overlapping clipped cards | 7 | 7 | 7 |

The screen veto lost the complete ticket crop
`unseen-ticket_stress_003-1`. The crop verifier also lost one
complete original crop (`c22-surface-02`) and three clipped
original crops (`c04-surface-01`, `c06-surface-01`,
`c09-surface-01`). The four remaining false-positive screens
are the original form, launcher, video, and file dialog.

## Why calibration did not transfer

All six Paytm clips have candidate boxes at the matching threshold.
Four fail after localization. The cut-line model scored the two
shallow Paytm bottom clips weakly even at the labeled bounds. It
scored the two missed Amazon Pay clips highly, but no operating
point improved clip recall while preserving validation matches and
safety. The calibration split had 45 screenshots, of which two were
real archives and 43 were generated. Good results on that split
did not predict which valid crops the filters would remove on the
regression suite.

The evaluator now records matched annotation IDs. Clip and crop
calibration require a candidate to retain each previously matched
ID. An equal-count test with two distinct labels confirmed that
recovering one crop cannot mask losing the other. The new field
also makes losses on the scored suites visible even when cohort
totals stay flat.

The release gate failed. Android stays in stub mode. For the next
training pass, add real scroll pairs that show the same card
complete and clipped above or below, including sticky bars, and
real coupon-like non-coupon screens. Split by app and capture
session before fitting. Keep the 79 images as regressions and
reserve new real layouts for final evaluation.

The three rerun reports are in `/private/tmp/ct-detector-round15`.
The code graph was available and returned no matches for the
experimental scripts, so their source was inspected directly.

## Follow-up using only saved data

The offline experiment froze the presence-only detector and fit two
corrections using 40 previously labeled real screenshots, including the
six CRED and Swiggy images matched to the phone's Coupons folder.
Decoded pixels and difference hashes found no exact or near duplicates
with the 79 regression images. The edge head learned from matched
locator proposals, using the cut-line features at the coordinates it
would actually see at inference. The crop verifier learned from emitted
proposals, including seven unmatched regions.

Threshold selection left one capture group out of each correction fit
and required each matched crop ID to survive. The frozen detector had
77/77 complete matches, 28/31 clipped matches, and no proposals on the
ten non-coupon calibration screens. No edge threshold added a clip
without a regression. The crop verifier had no negative-screen errors
to calibrate against. These folds cover the new correction fit. The
frozen detector had already seen the replay data.

Neither correction qualified. The 79-image rerun exactly matched the
presence-only report, retaining 16/17 details, 12/14 complete Flipkart
cards, and 6/6 Paytm locations. It correctly classified 2/6 Paytm clips
and 4/6 older Amazon Pay clips, with proposals on six of eight negative
screens. The older screen veto reduced that number to four but lost a
valid crop. Android remains in stub mode. No new holdout was available.

The experiment driver, split audit, calibration, geometry, and scored
reports are in `/private/tmp/ct-detector-saved-fit.WMO9Gm`.

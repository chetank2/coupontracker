# Coupon detector round fourteen

[Round thirteen](coupon-detector-round13.md) preserved the detail
and Flipkart floors and left four non-coupon screens with
proposals. The prior edge correction did not find a safe validation
operating point. This experiment adds independent cut-line
evidence and tests individual crop rejection.

## Candidate

The [cut-line benchmark](../../../scripts/benchmark_coupon_cutline.py)
learns from the horizontal edges of labeled training cards. It
samples a full-width grayscale strip around each edge, orienting
both the top and bottom so the card interior faces the same
direction. The model compares luminance and horizontal and
vertical gradients across the strip and inside and outside the
candidate columns. Small offsets account for the locator's edge
position error. Intact card edges and emitted regions on negative
training screens provide negative examples.

The crop verifier learns from proposals emitted by the frozen
presence-only pipeline. It uses existing visual, geometric, and
hashed crop text features. Proposals that match a single labeled
region at 0.50 IoU are valid training examples. Unmatched regions
are invalid, with unsupported crops excluded. The verifier can
remove a crop after final suppression, keeping suppressed boxes
out of the result.

The locator, presence-only model, ranking, and prior screen veto
remain frozen. Calibration uses the 45 validation screenshots.
The cut-line correction must add clipped matches. The crop
verifier must remove unmatched proposals. Neither can lower a
screen's complete or clipped match counts, increase false
completes, or add proposals to negative screens. If no qualifying
threshold is found, that correction stays off.

All 41 original and 38 archived holdout screenshots remain outside
training and calibration. The confidence and matching thresholds
and the 16/17 detail, 12/14 Flipkart, and 6/6 Paytm locator floors
are unchanged. No phone apps were opened.

```sh
python scripts/benchmark_coupon_cutline.py LOCATOR.onnx VISUAL.pt RANKER.pt OCR.json SPLIT.pt SCREEN.pt fit ROUND11_DATA POLICY.pt
python scripts/benchmark_coupon_cutline.py LOCATOR.onnx VISUAL.pt RANKER.pt OCR.json SPLIT.pt SCREEN.pt score POLICY.pt HOLDOUT.json RESULTS.json
```

## Results

Training used 4,196 cut-line samples with 936 positive labels and
718 emitted crop samples with 51 unmatched crops. No cut-line
threshold met the validation constraints. The crop verifier
selected 0.9902932644 and removed two of 98 validation proposals
without reducing the 49 complete or 30 clipped matches.

| Check | Round thirteen | Round fourteen |
| --- | ---: | ---: |
| Original detail panels | 16/17 | 16/17 |
| Complete Flipkart cards | 12/14 | 12/14 |
| Paytm clip geometries before classification | 6/6 | 6/6 |
| Paytm clips correctly classified | 2/6 | 2/6 |
| Older Amazon Pay clips correctly classified | 4/6 | 4/6 |
| Amazon Pay detail panel | 1/1 | 1/1 |
| Non-coupon screens with proposals | 4/8 | 4/8 |
| Original complete regions with verified geometry | 32/36 | 31/36 |
| Original clipped regions correctly classified | 35/46 | 32/46 |

The same form, launcher, video, and file dialog triggered
proposals. The crop verifier removed nine proposals on the
originals, including one valid complete and three valid clipped
regions. The disabled cut-line correction left the Paytm and
Amazon Pay counts unchanged. In a diagnostic, the model scored
the two missed Amazon Pay cut lines highly on the proposed boxes.
It gave the two shallow Paytm bottom cuts lower scores even with
exact labeled bounds and lower still on the proposed boxes.
Those individual scores do not override the validation gate.

The release gate failed and Android remains disabled. Descriptor
shape, edge ambiguity, post-ranking crop rejection, the corpus
validator and its 11 unit tests, pipeline invariants, and
`git diff --check` passed. The 79-image report and policy are in
`/private/tmp/ct-detector-round14`. The policy SHA-256 is
`3c4bd1af3b8e4a10c231596a76d242a5f0bc53aa42597958afe9ada116ef1f03`.

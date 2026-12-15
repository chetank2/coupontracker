# Coupon detector round eleven

[Round ten](coupon-detector-round10.md) retained geometry for all six
Paytm clips and matched the separate Amazon Pay detail. The remaining
three Paytm clips, two Amazon Pay clips, and three complete Flipkart
cards all had proposals at 0.50 IoU or better. None of those proposals
cleared the classification gate with the correct class.

## Candidate

The locator, proposal views, and frozen visual classifier are the
same as round ten. The [proposal ranker](../../../scripts/benchmark_coupon_proposal_ranking.py)
now sees the frozen surface and edge embeddings alongside the
class logits and geometry. This exposes visual evidence that was
discarded when the ranker saw only the four class logits.

[Viewport augmentation](../../../scripts/prepare_coupon_boundary_training.py)
uses archived training screenshots with a labeled clipping boundary.
It removes a band of scroll content near that boundary, preserves the
captured chrome, and maps the visible labels into the shorter image.
It adds cuts of different depths through previously whole cards. The
source images and generated variants are for training only. The
existing validation and scoring captures stay outside those variants.

Checkpoint selection now runs the validation screenshots through
final ranking and suppression. It measures complete, top and bottom
recall, proposal precision, negative-screen specificity, and the
rate of complete proposals overlapping clipped regions. All six
validation terms have equal weight. Validation loss breaks ties.

The release gate uses the same 0.10 proposal threshold, 0.75 proposal
pool IoU, 0.50 class threshold, and 0.40 final suppression IoU.
Matching uses the same one-to-one 0.50 IoU criterion. The same 41
originals and 38 holdouts remain excluded from checkpoint selection.
The previous 12/14 complete Flipkart floor, 6/6 Paytm geometry, and
detail gains remain requirements. No phone apps were opened.

```sh
python scripts/prepare_coupon_boundary_training.py ROUND9_DATA ROUND11_DATA --viewport-trims
python scripts/benchmark_coupon_proposal_ranking.py LOCATOR.onnx VISUAL.pt --scene-evidence fit ROUND11_DATA RANKER.pt
python scripts/benchmark_coupon_proposal_ranking.py LOCATOR.onnx VISUAL.pt --scene-evidence score RANKER.pt HOLDOUT.json RESULTS.json
```

## Results

The duplicate audit found no exact or near matches between 250
training and 45 validation screenshots and the 79 scored screenshots.
The 65 training-only viewport variants contained 75 complete,
51 top-clipped, 83 bottom-clipped, and 36 unsupported regions.

| Check | Round ten | Round eleven |
| --- | ---: | ---: |
| Complete Flipkart cards | 11/14 | 12/14 |
| Paytm clips available before classification | 6/6 | 6/6 |
| Paytm clips correctly detected | 3/6 | 1/6 |
| Paytm clips called complete | 2 | 2 |
| Complete Paytm cards | 12/16 | 10/16 |
| Older Amazon Pay clips correctly detected | 4/6 | 5/6 |
| Older Amazon Pay clips called complete | 2 | 1 |
| Separate Amazon Pay detail panel | 1/1 | 1/1 |
| Original detail panels | 15/17 | 14/17 |
| Original clips correctly detected | 35/46 | 33/46 |
| Original clips called complete | 1 | 0 |
| Non-coupon screens with a proposal | 4/8 | 5/8 |
| Original proposal precision | 79/126 | 74/117 |
| Independent suite proposal precision | 28/47 | 25/44 |

The Flipkart floor passed and the locator kept its Paytm coverage.
The Amazon Pay clip improvement still left one clipped card
classified complete. The original form no longer triggered a
proposal. The launcher and video regressed, joining the file
dialog, Battery Saver, and Timer among the negative screens that
triggered proposals. Paytm and original detail recall regressed.
The candidate failed the release gate and Android stays disabled.

Tests verified viewport chrome preservation, exact frozen visual
logits and locator parity, the original corpus validator and its
11 unit tests, candidate-pipeline invariants, and `git diff --check`.
Per-image reports are in `/private/tmp/ct-detector-round11`. The
ranker has SHA-256
`86abb39bc405d4f27cb247f2f314047d7c2dc01f319f87c3ff53769b3d05657e`.

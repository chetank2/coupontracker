# Coupon detector round seven

[Round six](coupon-detector-round6.md) lost six of the 17 original
detail panels in localization and marked all six older Amazon Pay
clips complete. This host experiment addresses those losses separately.

## Locator and edge training

The round-five locator and its full-image proposals are preserved.
Overlapping zoomed views may add regions up to the existing 50-region
limit. A zoomed proposal cannot replace a full-image proposal that
overlaps it at the suppression threshold. The same seam guard keeps
the zoomed views from creating a clipped card at an artificial cut.

The viewport classifier retrains on the round-four dataset. Its real
Amazon Pay scroll views include the same cards observed intact and
clipped. The training loop also compares intact card-edge strips with
simulated cuts of those same cards. For each simulation, the pixels
outside the cut come from the exterior of a real labeled clipping
boundary in the same screenshot. That gives the edge network a
positive and negative example with the same card appearance and
varying amounts of clipping. Only the edge loss uses simulated strips.
The positive surface and clipping class labels still come from the
existing training screenshots and proposal matches.

The pair loss favors a higher clipped-edge score for the cut view.
It uses the same shared top and bottom edge network and leaves the
classifier probability threshold at 0.50. No merchant, app, or
screenshot-coordinate rules are used.

## Independent holdouts and gate

The classifier uses 82 training and 18 validation images. The locator
is frozen. Paytm and Flipkart are independent of both models' training
and selection in this round. Their previous results make them
regression holdouts. Evaluation covers the same 41 originals and 38
additional screenshots, including those scrolling apps, the older
Amazon Pay clips, email and app detail layouts, rendered stress cases,
and eight non-coupon controls. The 100 training and validation images
passed decoded-pixel and difference-hash checks against all 79 scored
screens.

The gate was frozen before scoring. It retains 0.10 proposal confidence,
0.40 IoU suppression, 0.50 final class probability, and class-correct
matching at 0.50 IoU. It requires at least 80% recall and precision in
the applicable strata, zero complete predictions overlapping clipped
cards, and zero proposals on non-coupon controls. Android activation
also requires export parity and device crop ownership evidence.

```sh
python scripts/benchmark_coupon_completeness.py fit ROUND4_DATA ROUND5_LOCATOR.onnx PAIRED.pt --viewport --sticky-pairs
python scripts/benchmark_coupon_completeness.py score ROUND5_LOCATOR.onnx PAIRED.pt HOLDOUT.json RESULTS.json --viewport --preserve-full
```

## Results

The classifier used 114 simulated pairs derived from the training
screenshots. The best validation checkpoint came from epoch 15 of 18.
The locator preserved every full-image proposal on the 41 originals.

| Check | Round six | Round seven |
| --- | ---: | ---: |
| Original detail panels matched before classification | 11/17 | 17/17 |
| Original detail panels matched end to end | 9/17 | 16/17 |
| Original complete regions with verified geometry | 33/36 | 35/36 |
| Original clips correctly detected | 27/46 | 25/46 |
| Complete predictions overlapping original clips | 5 | 7 |
| Older Amazon Pay complete regions | 28/36 | 36/36 |
| Older Amazon Pay clips correctly detected | 0/6 | 3/6 |
| Complete predictions overlapping older Amazon Pay clips | 6 | 3 |
| Older Amazon Pay detail panel | 0/1 | 1/1 |
| Non-coupon screens with a proposal | 1/8 | 6/8 |

For independent scrolling, use round five as the baseline because
round six used these Paytm and Flipkart captures in training.

| Independent holdout | Round five | Round seven |
| --- | ---: | ---: |
| Paytm complete cards | 14/16 | 16/16 |
| Paytm clipped cards | 0/6 | 0/6 |
| Flipkart complete cards | 3/14 | 0/14 |
| Flipkart clipped cards | 0/7 | 1/7 |

The locator matched all 14 Flipkart complete regions, and none
survived as complete after classification. It also matched all six
older Amazon Pay clip regions. In a diagnostic using exact labeled
Amazon Pay bounds, every bottom-clipping probability was below
0.50. On the model's proposed bounds, three reached the clipping
decision. The remaining failures therefore depend on edge
classification as well as the proposal bounds. The gate failed and
the Android detector remains disabled.

The original corpus validator and its 11 tests, candidate pipeline
invariants, edge pair shape and mask checks, and `git diff --check`
passed. No phone apps were opened for this round.

The three per-screenshot reports, geometry-only report, and Amazon Pay
edge diagnostic are under `/private/tmp/ct-detector-round7`. The
classifier artifact `viewport-paired.pt` has SHA-256
`82575c173535b55d3da3846b4d8259ddae288aac3e7cd663dd74e309251f7e91`.
The locator is the unchanged
`/private/tmp/ct-detector-round5/geometry-fixed/weights/best.onnx`.

# Coupon detector round five

[Round four](coupon-detector-round4.md) still called all six older
Amazon Pay clipped regions complete. On the original corpus, its
reduction in false complete proposals came with lower clipping recall.
This round tests localization and completeness separately so each
failure can be measured.

## Captures and split

[The new labels](../../../app/src/test/resources/corpus/coupon_crop_detector_round5.json)
add three live Paytm Deals Store scroll positions and an Android
Battery Saver negative. The Paytm cards have 16 complete, two
top-clipped and four bottom-clipped colored panels. Merchant captions
outside those panels are excluded from the region boxes. Decorative
slivers without a visible offer are outside the labels.

The fresh suite combines these with the four round-four Flipkart
captures and the Amazon Pay detail capture. Paytm and Flipkart are
independent scrolling layouts held out from all training and validation,
with both clipping directions in each app. The 41 originals and older
real and rendered suites remain regressions. A decoded-pixel and
256-bit difference-hash audit found no overlaps between the 100
training and validation images and the 77 scored screenshots. Raw
Paytm and Battery Saver captures stay in the ignored local
`coupon-training/data/detector-round5-private` directory.

## Models and gate

[The host benchmark](../../../scripts/benchmark_coupon_completeness.py)
trains a separate context classifier for a single-class coupon
locator. The locator learns the visible rectangle for any coupon,
regardless of completeness. The classifier looks at the original image
inside and around that rectangle and predicts complete, top-clipped,
bottom-clipped, or background. It learns from ground-truth and jittered
boxes, model proposals matched to training labels, and background
regions. It does not use app names, fixed viewport coordinates, or
per-app thresholds.

The locator used the round-three checkpoint as initialization and all
82 round-four training and 18 validation images with geometry-only
labels. Train at 384 pixels with batch eight, seed 4207, eight frozen
layers, 20 epochs maximum, and seven-epoch patience. Training stopped at
18 epochs and selected epoch 11 on validation. The context classifier
used the original completeness labels. Its 18-epoch run selected by
macro validation recall with loss as the tie-breaker. The training
patch counts were 804 complete, 190 top, 178 bottom, and 143 background.

The gate was fixed before scoring. Geometry proposes at 0.10
confidence with 0.40 IoU suppression. The classifier emits a positive
only with probability at least 0.50. Match with class-correct
one-to-one 0.50 IoU. Retain 80% recall requirements for original
geometry, detail, and each fresh positive family. Require 80% clipping
recall for originals, older clip regressions, and each fresh list,
80% precision on original and fresh suites, zero complete predictions
on clipped cards, and zero proposals on negative screens. Android
activation also requires export parity and device crop ownership
evidence.

## Results

| Check | Round four | Round five |
| --- | ---: | ---: |
| Complete regions on original verified geometry | 34/36 | 30/36 |
| Original detail panels | 12/17 | 16/17 |
| Original top clips correctly detected | 9/21 | 4/21 |
| Original bottom clips correctly detected | 11/25 | 7/25 |
| Complete proposals overlapping original clips | 0 | 8 |
| Original proposal precision | 66/70 | 57/86 |
| Fresh Flipkart complete cards | 5/14 | 3/14 |
| Fresh Paytm complete cards | 3/16 | 14/16 |
| Fresh top clips correctly detected | 0/5 | 0/5 |
| Fresh bottom clips correctly detected | 0/8 | 0/8 |
| Complete proposals overlapping fresh clips | 0 | 4 |
| Fresh Amazon Pay detail | 0/1 | 0/1 |
| Older Amazon Pay clips correctly detected | 0/6 | 2/6 |
| Complete proposals overlapping older Amazon Pay clips | 6 | 4 |
| Prior rendered clips correctly detected | 0/10 | 3/10 |
| Non-coupon screens with a proposal across the suites | 0/8 | 4/8 |

Ignoring class, the locator matched one of seven Flipkart clipped
regions and four of six Paytm clipped regions. The classifier called
all four located Paytm clips complete. The new Battery Saver control
was clear. The original form, launcher, video, and file dialog had
false proposals. The gate failed and Android remains disabled.

The result separates two remaining problems. The locator needs
training examples of partially visible regions across more app
viewports. The classifier needs training examples that distinguish
an exposed card boundary from a card intersecting sticky navigation.
Both need separate validation before scoring another candidate on
these regression screens.

The exact local training and scoring artifacts are in
`/private/tmp/ct-detector-round5`. The locator export is
`geometry-fixed/weights/best.onnx` and its SHA-256 is
`a695f264bda93806db3b5d031c9ceadc2ddf3f0fed71e33d73150af2bc6d77d3`.
The classifier is `completeness.pt` with SHA-256
`697384150fbf25dda9963a2af57033802dca0c8887e91c41dd7f5f1b7aca9a33`.
The reports are `candidate-{fresh,round2,round3}.json`,
`previous-fresh.json`, and `geometry-ceiling.json`.

```sh
python scripts/benchmark_coupon_completeness.py prepare-geometry ROUND4_DATA GEOMETRY_DATA
python scripts/benchmark_coupon_completeness.py fit ROUND4_DATA ROUND3.onnx COMPLETENESS.pt
python scripts/benchmark_coupon_completeness.py score GEOMETRY.onnx COMPLETENESS.pt HOLDOUT.json RESULTS.json
```

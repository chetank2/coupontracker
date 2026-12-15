# Coupon detector round eight

[Round seven](coupon-detector-round7.md) preserved localization of all
14 complete Flipkart regions. The best-overlap proposal for six of
those regions was classified as background, and the other eight fell
below the confidence gate. On Paytm, two of six clips missed the
geometry match and all four located clips were classified as complete.
The earlier Amazon Pay suite contained three clips still called complete.

## Classifier and training

The locator, full-view proposal preservation, suppression, and scoring
thresholds are the same as round seven. The [classifier benchmark](../../../scripts/benchmark_coupon_completeness.py)
keeps coupon presence separate and predicts completeness categorically
among complete, top-clipped, and bottom-clipped. This avoids multiplying
two independent edge scores to choose a completeness class. The
completeness head sees both the screen-wide viewport strips and
card-centered luminance and gradient strips, retaining local corner
structure. The same edge encoder processes both orientations.

[The training generator](../../../scripts/prepare_coupon_boundary_training.py)
adds varied short rows and two-column grids to the existing round-four
dataset. It renders the full cards before clipping them behind a
randomized header and footer. It labels only the visible intersection
and adds ordinary account and activity panels as hard negatives.
The added views are simulated. Paytm and Flipkart are still independent
of training and checkpoint selection. Validation selects by macro
recall at the actual 0.50 decision threshold, with loss breaking ties.

The host rerun uses 79 screenshots, including the 41 originals,
independent Paytm and Flipkart lists, older Amazon Pay grids, fresh and
prior detail layouts, rendered stress cases, and eight non-coupon
controls. It retains the release gate from round seven. No phone apps
were opened.

```sh
python scripts/prepare_coupon_boundary_training.py ROUND4_DATA ROUND8_DATA
python scripts/benchmark_coupon_completeness.py fit ROUND8_DATA ROUND5_LOCATOR.onnx BOUNDARY.pt --viewport --boundary
python scripts/benchmark_coupon_completeness.py score ROUND5_LOCATOR.onnx BOUNDARY.pt HOLDOUT.json RESULTS.json --viewport --preserve-full --boundary
```

## Results

The 134 training and 36 validation images passed the duplicate audit
against the 79 scored images. The 18-epoch training run selected
epoch 14 on validation. The generated training examples contain
141 whole, 52 top-clipped, and 54 bottom-clipped card boxes.

| Check | Round seven | Round eight |
| --- | ---: | ---: |
| Complete Flipkart cards | 0/14 | 12/14 |
| Flipkart clipped cards | 1/7 | 1/7 |
| Complete Paytm cards | 16/16 | 15/16 |
| Paytm clipped cards | 0/6 | 0/6 |
| Older Amazon Pay clipped cards | 3/6 | 3/6 |
| Older Amazon Pay clips called complete | 3 | 3 |
| Original clips correctly detected | 25/46 | 31/46 |
| Original clips called complete | 7 | 3 |
| Original detail panels matched | 16/17 | 12/17 |
| Amazon Pay detail panel | 1/1 | 0/1 |
| Non-coupon screens with a proposal | 6/8 | 7/8 |
| Original proposal precision | 76/121 | 73/121 |
| Independent suite proposal precision | 18/49 | 28/63 |

Flipkart complete-card recall improved, while only 13 of its 34
proposals matched a labeled region and class. On Paytm, the unchanged
locator still missed two clips and the classifier called all four
located clips complete. On the older Amazon Pay lists it corrected
one previously missed clip and regressed a previously correct one.
The original form, launcher, file dialog, empty Downloads screen,
Battery Saver, Calculator, and Timer triggered proposals. The release
gate failed and the Android detector remains disabled.

The candidate artifact `/private/tmp/ct-detector-round8/boundary.pt`
has SHA-256
`3348685c94c736a58801a5993f83349e335d6662868488858115ef40d86644af`.
The per-screenshot reports are `candidate-independent.json`,
`candidate-round2.json`, and `candidate-round3.json` in the same
directory. The boundary orientation and gradient fixture, class
probabilities, deterministic rendering, original-corpus validator and
its 11 unit tests, pipeline invariants, and `git diff --check` passed.

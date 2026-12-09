# Coupon detector round six

[Round five](coupon-detector-round5.md) matched only five of 13 fresh
clipped regions before classification. The classifier marked four
of the matched clips complete. The two stages need different evidence.
Localization needs enough pixels to see the visible fragment.
Completeness needs the surrounding viewport edge as well as the card.

## Dataset

[The round-six manifest](../../../app/src/test/resources/corpus/coupon_crop_detector_round6.json)
moves seven previously evaluated Paytm and Flipkart screenshots into
training. They add 30 complete, five top-clipped, and eight bottom-clipped
boxes. The clipped boxes include cards disappearing under sticky
search and filter bars and behind bottom navigation. The 89 training
and 18 validation images passed the decoded-pixel and 256-bit
difference-hash audit against 74 scored screenshots. The original 41
remain outside training and checkpoint selection.

Two unused Paytm and Flipkart scroll positions are known-layout
diagnostics. Their viewport families and some of their cards are now
represented in training. The archived Myntra email offer and Swiggy
Partner Rewards offer are fresh layout tests. The Swiggy box covers the
complete foreground promotion, leaving the account-link cards and a
narrow side sliver outside it. Previous Amazon Pay, detail, negative,
and rendered clip regressions remain in evaluation. Raw new labels
reference only previously captured files held locally under the ignored
`coupon-training/data/detector-round6-private` directory.

## Locator and classifier

The single-class locator trains at 384 pixels, initialized from round
five, using AdamW with initial learning rate 0.0008, batch eight, seed
4207, eight frozen layers, 16 maximum epochs, and seven-epoch patience.
The candidate runs on the full screenshot plus two overlapping
full-width views. It discards boxes touching artificial tile seams,
maps valid boxes into the original image, and merges duplicates by
0.40 IoU suppression. This preserves more pixels per visible fragment
without using app-specific geometry.

The [viewport classifier](../../../scripts/benchmark_coupon_completeness.py)
uses a local region to predict coupon presence and full-width strips
centered on the proposed top and bottom edges to predict clipping.
A mask identifies the proposed horizontal extent in each strip. Both
strips put the card interior on the same side so one shared edge
network can learn from both clipping directions. The loss supervises
presence separately from each edge and trains edge labels only for
positive regions. A complete classification needs evidence from both
edges and coupon presence. A candidate clipped on both edges has no
supported output class and is suppressed.

The unchanged release gate uses 0.10 proposal confidence, 0.50 final
class probability and class-correct matches at 0.50 IoU. It requires
80% recall and precision in the applicable strata, zero complete
predictions on clips, and zero proposals on non-coupon controls.
Activation also needs two independent held-out scrolling families
with top and bottom clips, Android export parity, and device crop
ownership proof. This round's known-layout diagnostics do not supply
that independent evidence.

```sh
python scripts/benchmark_coupon_completeness.py prepare-geometry ROUND6_DATA GEOMETRY_DATA
python scripts/benchmark_coupon_completeness.py fit ROUND6_DATA ROUND5_LOCATOR.onnx VIEWPORT.pt --viewport
python scripts/benchmark_coupon_completeness.py score GEOMETRY.onnx VIEWPORT.pt HOLDOUT.json RESULTS.json --viewport
```

## Results

The locator completed 16 epochs and selected epoch 12 on validation.
The edge classifier selected epoch 18 on macro validation recall with
loss as a tie-breaker. Its training patches included 980 complete,
207 top-clipped, 218 bottom-clipped, and 222 background examples.

| Locator check before classification | Previous | New, full image | New, overlapping views |
| --- | ---: | ---: | ---: |
| Original clipped regions matched by geometry | 35/46 | 35/46 | 36/46 |
| Clips matched on the two known-layout scroll positions | 3/4 | 4/4 | 4/4 |
| Original detail regions matched by geometry | 17/17 | 11/17 | 11/17 |

| Full pipeline check | Round five | Round six |
| --- | ---: | ---: |
| Complete regions on original verified geometry | 30/36 | 33/36 |
| Original top clips correctly detected | 4/21 | 14/21 |
| Original bottom clips correctly detected | 7/25 | 13/25 |
| Complete proposals overlapping original clips | 8 | 5 |
| Original detail panels | 16/17 | 9/17 |
| Original proposal precision | 57/86 | 69/100 |
| Clips correctly detected on the two known-layout scroll positions | 1/4 | 2/4 |
| Complete proposals overlapping clips on those scroll positions | 2 | 1 |
| Fresh Myntra email offer | 0/1 | 1/1 |
| Fresh Swiggy Partner Rewards offer | 1/1 | 0/1 |
| Earlier Amazon Pay detail | 0/1 | 0/1 |
| Older Amazon Pay clips correctly detected | 2/6 | 0/6 |
| Complete proposals overlapping older Amazon Pay clips | 4 | 6 |
| Prior rendered clips correctly detected | 3/10 | 2/10 |
| Non-coupon screens with a proposal across the suites | 4/8 | 1/8 |

On the originals the improvement came primarily from classification.
The locator gained one clipped-region match, while the combined
pipeline gained 16 correct clipped predictions. Detail recall fell
at the locator, before completeness was decided. The full pipeline
still called all six older Amazon Pay clips complete. The launcher
remained the single false-positive non-coupon screen. The gate failed
and Android stays disabled.

The crop orientation and column mask fixture, original corpus
validator and its 11 unit tests, candidate-pipeline invariants, and
`git diff --check` passed. The previous detector's original result
rows reproduced byte for byte after the benchmark changes.

The exact local artifacts and per-image reports are under
`/private/tmp/ct-detector-round6`. The locator
`geometry/weights/best.onnx` has SHA-256
`ff52f4c705e76c4a07932e02e45bac68350b7ae321620c180b25ba78a14272ae`.
The classifier `viewport.pt` has SHA-256
`5526334aa8641c673cad088d1fab86d9536e1f837cf5eecd96c4dc5305f31baa`.

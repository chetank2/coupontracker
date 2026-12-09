# Coupon detector round nine

[Round eight](coupon-detector-round8.md) recovered 12 of 14 complete
Flipkart cards. Its five original detail misses were classification
errors, with overlapping proposals labeled clipped. Paytm had two
missing clip proposals and four located clips called complete. The
older Amazon Pay grids still had three clipped cards called complete.

## Candidate

The locator uses the same weights. Four overlapping quadrant views
can add smaller proposals after the existing full and vertical views.
Their coordinates map back to the original image, with the same
artificial-seam guard on both axes. The previous proposal list stays
first and cannot be displaced by the additional views.

The classifier keeps the round-eight weights and normalization
statistics frozen. A new branch sees the whole screenshot with a
mask for the candidate rectangle and adds learned corrections to
presence and completeness logits. Its final layer starts at zero,
so the untrained branch reproduces the previous classifier exactly.
The correction is shared by all layouts.

[Five archived Amazon Pay carousel captures](../../../app/src/test/resources/corpus/coupon_crop_detector_round9.json)
add real top and bottom clipping. The narrow horizontally cut
carousel neighbors are marked unsupported. Proposals that overlap
them above 0.25 IoU are excluded from background mining. The training
set also restores 22 previously unused rendered detail screens and adds 24 generated
non-coupon screens with icon grids, forms, and numeric controls.
Nine more generated controls are for validation. Paytm, Flipkart,
the older Amazon Pay grid captures, and all other scoring images
stay outside classifier training and selection. The older Amazon
Pay test is a known-app regression on separate captures.

The release gate uses the same 0.10 geometry threshold, 0.40 IoU
suppression, 0.50 classification threshold, and class-correct
0.50 IoU matching. It still requires at least 80% recall and
precision in the applicable strata, zero complete predictions
over clips, and zero proposals on non-coupon controls. This round
also treats the previous 12/14 Flipkart complete matches as a
regression floor. Android activation requires export parity and
on-device crop ownership evidence.

```sh
python scripts/prepare_coupon_boundary_training.py ROUND8_DATA ROUND9_DATA \
  --detail-replay ROUND2_DATA --archive app/src/test/resources/corpus/coupon_crop_detector_round9.json
python scripts/benchmark_coupon_completeness.py fit ROUND9_DATA LOCATOR.onnx LAYOUT.pt \
  --viewport --boundary --initialize-layout ROUND8.pt --quadrants
python scripts/benchmark_coupon_completeness.py score LOCATOR.onnx LAYOUT.pt HOLDOUT.json RESULTS.json \
  --viewport --boundary --preserve-full --layout --quadrants
```

## Results

The duplicate audit found no exact or near matches between 185
training and 45 validation screenshots and the 79 scored screenshots.
Training selected epoch five of 18. All frozen weights and
normalization buffers matched the round-eight checkpoint exactly
after training.

| Check | Round eight | Round nine |
| --- | ---: | ---: |
| Complete Flipkart cards | 12/14 | 12/14 |
| Flipkart clips correctly detected | 1/7 | 1/7 |
| Paytm clips found by geometry | 4/6 | 4/6 |
| Paytm clips correctly classified end to end | 0/6 | 0/6 |
| Complete Paytm cards | 15/16 | 14/16 |
| Older Amazon Pay clips correctly detected | 3/6 | 4/6 |
| Older Amazon Pay clips called complete | 3 | 2 |
| Original detail panels | 12/17 | 14/17 |
| Amazon Pay detail panel | 0/1 | 0/1 |
| Non-coupon screens with a proposal | 7/8 | 5/8 |
| Original clips correctly detected | 31/46 | 30/46 |
| Original proposal precision | 73/121 | 77/123 |
| Independent suite proposal precision | 28/63 | 28/64 |

The extra views recovered one more original top clip at the locator
and no new Paytm clip. Two Paytm clips remain unlocated and the other
four are still classified as complete. The Calculator and Timer
controls no longer trigger proposals. The form, launcher, file
dialog, empty Downloads screen, and Battery Saver remain false
positives. The release gate failed and the detector remains disabled.

The original corpus validator and its 11 unit tests, pipeline
invariants, frozen initialization parity, proposal bounds, and
`git diff --check` passed. All evaluation was offline with archived
screenshots.

Per-screenshot results are under `/private/tmp/ct-detector-round9`
in `candidate-independent.json`, `candidate-round2.json`, and
`candidate-round3.json`. The selected `layout.pt` has SHA-256
`c8500ae74867be28f1a6fa0392066caba6faac4bcad9fac1b260739cb30ffe02`.

# Coupon detector round two

The first pilot missed every manually boxed original detail panel and
labeled clipped cards as complete. The next training set adds the missing
geometry rather than changing Android's ownership checks.

## Data and split

[New real labels](../../../app/src/test/resources/corpus/coupon_crop_detector_round2.json)
box two additional detail screenshots and five fresh holdout positives.
The fresh positives cover foreground coupon overlays and a dark partner
offer. Four additional real screens without coupons are labeled for
training and four are reserved for the holdout. The repeated IKEA screen
was excluded. The eight real screenshots evaluated as the previous pilot's
holdout are training inputs this round.

[Dataset preparation](../../../scripts/prepare_coupon_detector_round2.py)
creates 125 training and 18 validation images. Training includes 22
distinct archived images, nine geometrically relabeled scroll crops
and 94 rendered examples. Nineteen training images have no coupon
labels. The training set contains 183 complete, 48 top-clipped and 44
bottom-clipped boxes. Spatial training augmentation is disabled because
an augmentation that clips a complete card without relabeling it teaches
the wrong class.

The 41 originals remain outside training and checkpoint selection.
The new holdout has nine real screenshots and eight separately rendered
ticket-style scrolling screenshots. Real and rendered metrics are
reported separately. A decoded pixel and 256-bit difference-hash audit
found no exact or near-duplicate pairs between the 143 training and
validation images and the 58 scored images. A visual review corrected
one misplaced embedded-offer box before the final model trained from the
original pilot checkpoint.

## Promotion criteria fixed before scoring

Use the fixed-size exported model at the Android manifest's 0.50
confidence setting. Require at least 80% complete-region recall in
each of the original verified geometry, original detail panels and
fresh real positive groups. Require at least 80% matching of supported
top/bottom clipped regions in the originals and rendered stress set.
Require no complete proposals overlapping clipped cards at 0.50 IoU,
zero proposals on the known non-coupon controls and at least 80%
proposal precision across the originals and fresh real screens. A
host pass still requires Android export parity and device crop ownership
checks before enabling the model.

Train with the previous pilot checkpoint as a starting point, 384-pixel
input, seed 4207, batch eight, 30 epochs maximum, 10-epoch patience and
eight frozen layers. Choose the checkpoint on the 18-image validation
split. Test the exported ONNX model with the same matcher as round one.
The fresh real split has two positive layout families and does not provide
a new independent real clipped-list family. Its rendered counterpart
exercises clipping but is separate evidence.

## Results

Both ONNX exports used 0.50 confidence, class-aware suppression at 0.40
IoU and one-to-one matches at 0.50 IoU with the correct class. The
30-epoch training run selected the epoch 23 checkpoint on validation.

| Metric | Previous | Round two | Gate |
| --- | ---: | ---: | --- |
| Complete regions on originals with verified bounds | 21/36 | 22/36 | Fail |
| Original detail panels | 0/17 | 17/17 | Pass |
| Complete regions on fresh real screens | 1/5 | 5/5 | Pass |
| Top/bottom clipped regions on originals | 0/46 | 8/46 | Fail |
| Top/bottom clipped regions on rendered stress screens | 0/10 | 1/10 | Fail |
| Complete regions on rendered stress screens | 0/16 | 8/16 | Diagnostic |
| Complete proposals overlapping a clipped region | 12 | 0 | Pass |
| Non-coupon controls with any proposal | 4/5 | 1/5 | Fail |
| Original proposal precision | 21/56 | 47/49 | Pass |
| Fresh real proposal precision | 1/8 | 5/7 | Fail |

The original geometry total hides a regression. Cases 2–21 each contain
one complete card. They went from 20/20 to 11/20, while the three
multi-card cases went from 1/16 to 11/16. The remaining false positive
screen was the Android launcher. It received a complete proposal at
0.829 and a bottom-clipped proposal at 0.661. Two side-clipped labels
in the originals fall outside the model's supported clipping classes.

Android stays in stub mode. The next training set needs independently
boxed real scrolling lists at multiple scroll positions, complete cards
amid clipped neighbors, and non-coupon screens with visually similar
panels. Reserve real app/layout families for a separate held-out test.
The original 41 and both fresh suites are now measured regression sets.

The local ONNX candidate is
`/private/tmp/ct-detector-round2/final/weights/best.onnx`, SHA-256
`fa1297d4d3cbbaff103184ebf994028b6779b61a5149778bde32c6d113af3268`.
Per-screen results for both exports are in
`/private/tmp/ct-detector-round2/round2-results.json` and
`/private/tmp/ct-detector-round2/previous-on-fresh.json`. The training
parameters are in `/private/tmp/ct-detector-round2/final/args.yaml`.
The corpus validator, its 11 unit tests, pipeline invariants, and
`git diff --check` passed. A second dataset build reproduced every image
and label byte for byte.

```sh
python scripts/prepare_coupon_detector_round2.py /tmp/round2-data
python scripts/evaluate_coupon_crop_detector.py MODEL.onnx /tmp/round2-results.json \
  --confidence 0.50 --holdout /tmp/round2-data/holdout.json
```

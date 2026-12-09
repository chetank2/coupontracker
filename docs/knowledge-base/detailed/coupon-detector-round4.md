# Coupon detector round four

The [round-three model](coupon-detector-round3.md) made 17 complete
proposals overlapping known clipped cards at 0.50 IoU across the
original and Amazon Pay regression screens. Six of those proposals had
an overlapping clipped prediction above the app's confidence threshold.
The other 11 had none, including all six Amazon Pay errors. Changing
cross-class suppression would leave those errors in place.

## Real scroll pairs

[The new labels](../../../app/src/test/resources/corpus/coupon_crop_detector_round4.json)
record the visible intersection of each card and its list viewport.
Two live Amazon Pay captures show the same offers at distinct scroll
positions. Their labels change from complete to top-clipped or from
bottom-clipped to complete as the viewport changes. The training
additions contain seven complete, two top-clipped and one bottom-clipped
region. Earlier CRED and Swiggy captures supply other real app layouts.
The capture and labeling procedure uses no merchant-specific inference
rules.

The new holdout contains four Flipkart scroll positions and one live
Amazon Pay detail page. The Flipkart screenshots supply 14 complete,
three top-clipped and four bottom-clipped regions. The detail label
includes the primary offer and the visible redemption steps carrying
its code. The raw screenshots are stored locally under the ignored
`coupon-training/data/detector-round4-private` directory.

The phone disconnected after these captures. Flipkart is one new
scrolling family and Amazon Pay detail is a different page layout.
Previously evaluated Amazon Pay grids stay in regression and belong to
an app family now represented in training. They do not count as a
second fresh scrolling family. The original 41 and the previous real
and rendered holdouts remain outside training and checkpoint selection.

## Training and evaluation

The [dataset builder](../../../scripts/prepare_coupon_detector_round3.py)
replays the round-three dataset and adds the paired live Amazon Pay
screens. It audits 100 training and validation images against 73 scored
images using decoded pixel hashes and 256-bit difference hashes.
The 82 training and 18 validation images are separate from the tests.

Start with the round-two checkpoint, which retained detail recall on
the regression suite. Train at 640 pixels to preserve more boundary
detail and match the manifest's declared input. Use AdamW with a
0.0005 initial learning rate, seed 4207, batch four, eight frozen
layers, at most 16 epochs and seven-epoch patience. Disable spatial
augmentation that could alter clipping labels. Select the checkpoint
on validation and export fixed-shape ONNX at opset 17.

The gate retains 80% complete recall on original geometry, original
detail pages and each fresh positive layout. It requires 80% clipping
recall on originals, prior real and rendered clip suites, and new
real clips. Report top and bottom separately. Require zero complete
proposals over clipped cards, zero proposals on known non-coupon
controls, and at least 80% proposal precision on originals and fresh
real screens. Use the existing 0.50 confidence and 0.50 match IoU.
Activation also needs two independent fresh scrolling families with
both clipping directions, Android export parity, and device crop
ownership evidence.

```sh
python scripts/prepare_coupon_detector_round3.py /tmp/round3-data /tmp/round4-data \
  --keep-replay-training --labels app/src/test/resources/corpus/coupon_crop_detector_round4.json \
  --regression-holdout /tmp/round2-data/holdout.json
python scripts/evaluate_coupon_crop_detector.py MODEL.onnx /tmp/round4-results.json \
  --confidence 0.50 --holdout /tmp/round4-data/holdout.json
```

## Results

Training completed 16 epochs. Validation selected the epoch 13
checkpoint. Both exports were scored on all 73 screenshots with the
same confidence and matching criteria.

| Check | Round three | Round four | Gate |
| --- | ---: | ---: | --- |
| Complete regions on originals with verified bounds | 35/36 | 34/36 | Pass |
| Original detail panels | 13/17 | 12/17 | Fail |
| Original top clips correctly found | 10/21 | 9/21 | Fail |
| Original bottom clips correctly found | 17/25 | 11/25 | Fail |
| Complete proposals overlapping clipped cards on originals | 11 | 0 | Pass |
| Original proposal precision | 75/95 | 66/70 | Pass |
| Older Amazon Pay bottom clips correctly found | 0/6 | 0/6 | Fail |
| Complete proposals overlapping older Amazon Pay clips | 6 | 6 | Fail |
| Complete cards on fresh Flipkart screens | 12/14 | 5/14 | Fail |
| Fresh Flipkart top clips correctly found | 0/3 | 0/3 | Fail |
| Fresh Flipkart bottom clips correctly found | 0/4 | 0/4 | Fail |
| Complete proposals overlapping fresh Flipkart clips | 1 | 0 | Pass |
| Fresh Amazon Pay detail panel | 0/1 | 0/1 | Fail |
| Prior rendered clips correctly found | 2/10 | 0/10 | Fail |
| Non-coupon controls with a proposal across all suites | 4/7 | 0/7 | Pass |

The new detector made fewer unsafe complete proposals on originals and
Flipkart. It also emitted fewer correct proposals there, and it still
called every older Amazon Pay clip complete. The drop in unsafe
proposals does not demonstrate that the model learned to detect
clipping. Android stays disabled.

The local ONNX export is
`/private/tmp/ct-detector-round4/candidate/weights/best.onnx`, SHA-256
`5947fd02a9d1d77eb358910a84929e589af675e30a5d8c13f4ee576db6f89325`.
The six per-image reports are under `/private/tmp/ct-detector-round4`
with names `previous-round{2,3,4}.json` and
`candidate-round{2,3,4}.json`. The corpus validator, its 11 unit tests,
pipeline invariants, a clipping-metric fixture, and `git diff --check`
passed. Rebuilding reproduced all prepared images, labels, and the
holdout manifest.

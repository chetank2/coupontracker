# Coupon detector round three

[Round two](coupon-detector-round2.md) recovered detail-panel recall
while losing nine complete-card matches in the original scrolling
lists. Most clipped cards still went undetected. This round adds real
list screenshots at different scroll positions and keeps the Android
proposal and crop-ownership path outside the experiment.

## Labeled data

[The label manifest](../../../app/src/test/resources/corpus/coupon_crop_detector_round3.json)
pins the images by SHA-256 and records normalized visible bounds.
Training adds four CRED list captures, two Swiggy voucher-grid
captures, and five Android Settings screens without coupons. The new
positive training labels cover 14 complete, three top-clipped and six
bottom-clipped cards. Colors in the local annotation sheets identify
complete, top-clipped and bottom-clipped regions. Every box was visually
reviewed against its image. Some earlier phone captures contained the
same offers as the originals and were excluded.

The 41 originals are kept out of training and checkpoint selection.
CRED and Swiggy remain represented by distinct captures in the training
and original regression sets, so that regression set tests known layouts.
The fresh test holds out the entire Amazon Pay grid family, a distinct
jackpot popup, Calculator and Clock. It has 37 complete labels and six
bottom-clipped labels. The seven Amazon grids were captured in the same
app and include successive positions in the same list. They count as one
layout family for release evidence. No fresh real top-clipped screenshot
or second independent scrolling layout was available in this split.

Raw screenshots remain in the ignored local directory
`coupon-training/data/detector-round3-private`. The positive captures
came from the connected phone's Coupons folder. The non-coupon controls
were captured from the named system screens. Only the label metadata
and preparation script are part of the workspace changes.

[Dataset preparation](../../../scripts/prepare_coupon_detector_round3.py)
replays all previous real training images and real-image crop derivatives.
It retains 38 rendered training images from round two and reuses the
18-image validation split. The result is 80 training and 18 validation
images. A decoded-pixel hash and 256-bit difference hash check compares
training and validation against all 68 scored images, including the
previous holdout. The gate rejects pairs at Hamming distance 12 or less.
The check found no pairs. The same difference-hash check found no
near-duplicates between the 14 new complete training card crops and
the 53 original complete crop labels.

## Training and gate

Fine-tune the round-two checkpoint on CPU with 384-pixel inputs, seed
4207, batch eight, up to 24 epochs, 10-epoch patience, and eight frozen
layers. Disable geometry-altering augmentation to preserve the clipping
labels. Select the checkpoint on validation and export fixed-shape ONNX
at opset 17. Score both candidates at 0.50 confidence using class-aware
suppression at 0.40 IoU and one-to-one matching at 0.50 IoU with the
correct completeness class.

The gate was fixed before training and scoring. It retains the 80%
recall and precision requirements on the original and fresh real
suites, checks fresh positive recall by layout family, and requires at
least 80% clipping recall on originals, fresh real screens and the
prior rendered stress suite. A pass also requires zero complete
proposals overlapping clipped cards and zero proposals on known
non-coupon controls. Deployment requires a second independent real
scrolling family, coverage of both clipping directions in the fresh
test, Android export parity, and on-device crop ownership proof.

```sh
python scripts/prepare_coupon_detector_round2.py /tmp/round2-data
python scripts/prepare_coupon_detector_round3.py /tmp/round2-data /tmp/round3-data
python scripts/evaluate_coupon_crop_detector.py MODEL.onnx /tmp/round3-results.json \
  --confidence 0.50 --holdout /tmp/round3-data/holdout.json
```

## Results

Training stopped at epoch 18 with the epoch eight checkpoint selected.
The comparison uses both exported models on the same frozen labels.

| Metric | Round two | Round three | Gate |
| --- | ---: | ---: | --- |
| Complete regions on originals with verified bounds | 22/36 | 35/36 | Pass |
| Original single-card scrolling screens with a complete match | 11/20 | 20/20 | Diagnostic |
| Original detail panels | 17/17 | 13/17 | Fail |
| Correctly classified clipped regions on originals | 8/46 | 27/46 | Fail |
| Complete proposals overlapping clipped regions on originals | 0 | 11 | Fail |
| Original proposal precision | 47/49 | 75/95 | Fail |
| Complete regions on fresh Amazon Pay grids | 31/36 | 35/36 | Pass |
| Complete regions in the fresh jackpot popup | 1/1 | 1/1 | Pass |
| Correctly classified clipped regions on fresh Amazon Pay grids | 0/6 | 0/6 | Fail |
| Complete proposals overlapping clipped regions on Amazon Pay | 6 | 6 | Fail |
| Fresh real proposal precision | 32/40 | 36/47 | Fail |
| Fresh non-coupon controls with a proposal | 2/2 | 0/2 | Pass |
| Original and previous real non-coupon controls with a proposal | 1/5 | 4/5 | Fail |
| Correctly classified clipped regions in the prior rendered suite | 1/10 | 2/10 | Fail |

The new training repaired complete-card recall on the known CRED
lists. It still classified every clipped Amazon Pay card as complete
and introduced 11 complete proposals over clipped regions in the
originals. The four older negative hits were the original form, the
launcher, a video, and a file dialog. The form received a complete
proposal at 0.879 confidence. This model stays disabled on Android.

Future real list labels need clips behind top and bottom in-app
navigation across independent families. Keep older detail and
non-coupon cases in the release regression suite as list training
changes.

The local candidate is `/private/tmp/ct-detector-round3/candidate/weights/best.onnx`
with SHA-256 `746dc19bc991ce63b84842a9e53a3850d43700537e0926e5e527a888e862e295`.
Per-image reports are `candidate-on-fresh.json`,
`candidate-prior-regression.json`, and `previous-on-fresh.json` under
`/private/tmp/ct-detector-round3`. The corpus validator, its 11 unit
tests, pipeline invariants and `git diff --check` passed. Rebuilding
the dataset reproduced all images, labels and the holdout manifest.

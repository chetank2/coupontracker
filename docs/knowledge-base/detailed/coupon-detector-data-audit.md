# Coupon detector data audit and pilot

The Android assets still declare the detector unavailable. The existing
Stage 1 checkpoint was trained for five epochs on a small legacy corpus.
Its train and validation folders share an exact image. Two of the
training entries are 1×1 placeholders. The historical validation log
reported 0.213 mAP50 and 0.0837 mAP50–95. The legacy ONNX model produced
zero proposals at confidence 0.25 on the evaluation sets below.

The archive has 79 region-annotated screenshots with 22 distinct decoded
source images. Its annotations name fields, not complete coupon surfaces.
The 38 annotations in the separate collection are field records as well.
The legacy Stage 2 set has 11 field-labeled crops, with eight assigned to
training and three to validation.
The 41-original oracle has verified bounds for 23 screenshots, field
labels for 17 detail screenshots and one non-coupon image. Those 41
screenshots stayed out of training and validation.

## Pilot and evaluation

The pilot fine-tuned the legacy YOLOv8n checkpoint at 384 pixels with seed
19, batch 4, 35 epochs, eight frozen layers and CPU training. It used
eight manually boxed real screenshots and ten usable legacy synthetic
images. Two real screenshots were used for checkpoint selection. Eight
archived screenshots were reserved by layout family, covering photographed
reward lists, a paper coupon, subscription offers and a dark reward list.
A decoded pixel hash and perceptual hash scan found no duplicate pairs
between pilot training or validation and the scored screenshots. This
small holdout measures transfer to those families only.

[Benchmark labels](../../../app/src/test/resources/corpus/coupon_crop_detector_benchmark.json)
record the split, source hashes and manual boxes. For the 17 detail
screens, the new diagnostic box encloses the visible primary offer and
redemption panel. These hand-marked boxes supplement the oracle for
detector testing and do not alter the oracle or authorize a field crop.

The table uses the fixed-size ONNX export, class-aware non-maximum
suppression at 0.40 IoU, and the existing one-to-one matcher at 0.50 IoU.
A match also requires the correct completeness class. Two horizontally
clipped oracle surfaces are reported as unsupported by the current
three-class model. This tests raw proposals on the host before Android
ownership validation.

| Evaluation | Complete labels | Matched at 0.25 | Matched at 0.50 |
| --- | ---: | ---: | ---: |
| 23 original screens with verified bounds | 36 | 24 | 21 |
| 17 original detail panels | 17 | 0 | 0 |
| 8 held-out screenshots | 16 | 4 | 4 |

At 0.25 the pilot made 73 proposals on the 41 originals. Seventeen
complete predictions overlapped a clipped card by at least 0.50 IoU.
It emitted two proposals on the negative image. It detected none of
the clipped regions with the correct class. At the Android manifest's
0.50 confidence setting it still made a proposal on that negative
and produced 12 complete predictions overlapping clipped cards.
The pilot failed the geometry and generalization checks.

The portable pilot is at
`/private/tmp/ct-detector-audit/pilot/weights/best.onnx` for this workspace
session. Its SHA-256 is
`00ece52f79a4e3fec38d4f33e2b4454120624206db22723621b7d9c6dc574f14`.
The earlier PyTorch evaluation used rectangular inputs and measured
slightly different outcomes. Use the fixed ONNX evaluation for this
artifact.

Reproduce the proposal test with Python 3.11 and `numpy`, `Pillow` and
`onnxruntime` installed.

```sh
python scripts/evaluate_coupon_crop_detector.py MODEL.onnx /tmp/detector-results.json
```

## What the next detector needs

Prioritize independent, human-verified card boxes from the missed
families, especially borderless detail pages, clipped scrolling lists
and photos. Add hard negatives such as product imagery, rewards chrome
and screens without coupons. Keep screenshots from the same source
layout in one split. The 41 originals and current held-out screenshots
are regression sets now. Reserve additional source families for the
next promotion decision.

A trained Stage 1 detector should feed proposed boxes into the existing
measurement and ownership checks. The current two-stage runtime also
requires a Stage 2 asset, which remains a placeholder. Evaluate Stage 1
separately before coupling crop proposals to field detection. Any
Android replacement needs export parity and device crop evidence before
enabling the manifest.

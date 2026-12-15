# Coupon detector round twelve

[Round eleven](coupon-detector-round11.md) restored the Flipkart
floor and found five of six older Amazon Pay clips. It regressed
Paytm clipping, detail recall, and negative-screen specificity.

## Candidate

The [split-evidence benchmark](../../../scripts/benchmark_coupon_split_evidence.py)
starts from round ten, which retained all six Paytm geometries and
matched 15 of 17 original detail panels. The locator, original
visual classifier, round-ten logits, and localization-quality
ranking head remain frozen. Two independent heads learn residual
corrections to coupon presence and completeness. Both corrections
start at zero.

Presence sees local visual embeddings, screenshot context, and
hashed tokens from OCR lines mostly inside the candidate. The
[host OCR adapter](../../../scripts/coupon_benchmark_text_evidence.swift)
runs local macOS Vision and stores text bounds, token hashes, and
hashed character trigrams. It emits no raw OCR text. Token
features only affect coupon presence. They do not select a clip
class or provide coupon field values.

Completeness sees geometry, frozen boundary embeddings, and
gradient summaries on either side of the proposed horizontal
edges. The head uses the same evidence for every app and layout.
It does not use OCR tokens.

The candidate uses the same 250 training and 45 validation
screenshots as round eleven. The OCR cache contains training,
validation, and scoring images. Fitting reads only the prepared
training and validation paths. The original 41 and 38 holdouts
are evaluated with the existing gate. No phone apps were opened.
The host OCR evidence would need Android parity before enablement.

```sh
swiftc scripts/coupon_benchmark_text_evidence.swift -o text-evidence
./text-evidence < IMAGE_PATHS.json > OCR.json
python scripts/benchmark_coupon_split_evidence.py LOCATOR.onnx VISUAL.pt ROUND10.pt OCR.json fit ROUND11_DATA SPLIT.pt
python scripts/benchmark_coupon_split_evidence.py LOCATOR.onnx VISUAL.pt ROUND10.pt OCR.json score SPLIT.pt HOLDOUT.json RESULTS.json
```

## Results

Local OCR returned text regions for all 374 input images. The
40-epoch run selected epoch nine on validation.

| Check | Round eleven | Round twelve |
| --- | ---: | ---: |
| Complete Flipkart cards | 12/14 | 10/14 |
| Paytm clip geometries before classification | 6/6 | 6/6 |
| Paytm clips correctly classified | 1/6 | 3/6 |
| Paytm clips called complete | 2 | 1 |
| Older Amazon Pay clips correctly classified | 5/6 | 4/6 |
| Separate Amazon Pay detail panel | 1/1 | 0/1 |
| Original detail panels | 14/17 | 7/17 |
| Non-coupon screens with a proposal | 5/8 | 6/8 |
| Original clips correctly classified | 33/46 | 37/46 |

A diagnostic rerun enabled one learned correction at a time
over the same round-ten baseline. The presence-only correction
matched 16/17 original detail panels and 12/14 Flipkart cards,
but triggered six of eight negative screens. The edge-only
correction correctly classified four Paytm clips, while original
detail fell to 7/17 and Flipkart to 9/14. The diagnostic identifies
the edge correction as the source of the detail and Flipkart
regressions. The combined candidate failed the release gate.
Android remains disabled.

Exact baseline parity, crop-local token assignment, unchanged
localization-quality output, the corpus validator and its 11
unit tests, pipeline invariants, and `git diff --check` passed.
The candidate and both diagnostic results are in
`/private/tmp/ct-detector-round12`. The classifier `split.pt`
has SHA-256
`ffddc1eb1326b090799da71648009e7feec556f708c4b16ba66578c24cd493ac`.

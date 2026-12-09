# Coupon detector round thirteen

[Round twelve](coupon-detector-round12.md) showed that the
presence-only path matches 16 of 17 original detail panels and
12 of 14 complete Flipkart cards. It still misclassifies clips
and emits proposals on six of eight non-coupon controls.

## Candidate

The [selective benchmark](../../../scripts/benchmark_coupon_selective_corrections.py)
freezes the presence-only path, locator, and ranking scores.
One regularized logistic verifier estimates whether the existing
edge head's proposed top or bottom clip decision matches a labeled
training crop. The other estimates whether the whole screen lacks
a coupon using aggregated visual, geometric, and hashed text
features. Neither uses merchant names or app identifiers.

Both verifiers train on the 250 prepared training screenshots.
The 45 validation screenshots choose their operating points before
scoring. The clip correction must add a matched clipped region
without lowering complete or clipped match counts on any validation
screen. It must also avoid increasing complete-on-clipped errors or
negative screens with proposals. The screen veto must reduce
negative-screen proposals without vetoing any validation screen
that contains a labeled coupon. A verifier with no qualifying
operating point leaves the frozen baseline decision in place.

The existing detector confidence, suppression, and one-to-one
matching thresholds remain in force. All 41 originals and 38
archived holdouts stay outside fitting and calibration. The release
requires at least 16/17 original detail panels, 12/14 complete
Flipkart cards, 6/6 Paytm clip geometries, and the existing recall,
precision, and safety gates. No phone apps were opened.

```sh
python scripts/benchmark_coupon_selective_corrections.py LOCATOR.onnx VISUAL.pt RANKER.pt OCR.json SPLIT.pt fit ROUND11_DATA POLICY.pt
python scripts/benchmark_coupon_selective_corrections.py LOCATOR.onnx VISUAL.pt RANKER.pt OCR.json SPLIT.pt score POLICY.pt HOLDOUT.json RESULTS.json
```

## Results

Training used 142 eligible clip proposals, of which 78 had the
correct alternate class and geometry, and 237 screens with
proposals, of which 39 contained no labeled coupon. No clip
threshold met the validation constraints. The selected screen-veto
operating point was 0.5132654905. It reduced negative validation
screens with proposals from four to zero while preserving all 49
complete and 30 clipped validation matches.

| Check | Presence-only baseline | Selective candidate |
| --- | ---: | ---: |
| Complete Flipkart cards | 12/14 | 12/14 |
| Paytm clips available before classification | 6/6 | 6/6 |
| Paytm clips correctly classified | 2/6 | 2/6 |
| Older Amazon Pay clips correctly classified | 4/6 | 4/6 |
| Amazon Pay detail panel | 1/1 | 1/1 |
| Original detail panels | 16/17 | 16/17 |
| Non-coupon screens with a proposal | 6/8 | 4/8 |
| Rendered complete regions | 1/16 | 0/16 |

Battery Saver and Timer stopped triggering proposals. The original
form, launcher, short video, and file dialog still did. The veto
also removed the only matched complete rendered ticket region.
The Paytm and Amazon Pay clipping errors remain. The candidate
failed the release gate, and Android remains disabled.

Exact frozen-baseline and locator parity, the original corpus
validator and its 11 unit tests, candidate-pipeline invariants, and
`git diff --check` passed. The 79-image result is in
`/private/tmp/ct-detector-round13/candidate.json`. The policy
checkpoint `policy.pt` has SHA-256
`6c0ed6ffada44c86116008d51bca0a98e68f18159325e421911ab36aa2acc443`.

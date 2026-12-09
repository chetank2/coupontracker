# Coupon detector round ten

[Round nine](coupon-detector-round9.md) found 12 of 14 complete
Flipkart cards and four of six older Amazon Pay clips. It still
missed all six Paytm clips, the Amazon Pay detail, and triggered
proposals on five of eight non-coupon screens.

## First loss

Before suppression, the Paytm locator already proposed individual
boxes for the two shallow bottom fragments. Their best IoUs with
the labels were 0.737 and 0.683. Early suppression replaced both with
a wide row at 0.401 IoU to each fragment. The older Amazon Pay detail
also had a stronger proposal before suppression. This round tests
whether retaining competing hypotheses through classification gives
them a fair ranking.

## Candidate

The [ranking benchmark](../../../scripts/benchmark_coupon_proposal_ranking.py)
keeps alternative shapes in a proposal pool at 0.75 IoU. The
full-image and overlapping vertical views retain the 0.10 proposal
confidence threshold. The final class threshold stays at 0.50 and
the final suppression threshold stays at 0.40. Classification now
precedes final suppression.

A small learned ranker uses the frozen round-nine visual classifier,
locator scores, box geometry, and comparisons with the nearest
aligned rows and side-by-side proposals. These features apply
uniformly to every screenshot. It learns corrected class scores
and the quality of the crop geometry against labeled training
regions. Class probability and predicted crop quality determine
which competing box is ranked first. It learns a background target
for proposals below 0.50 IoU to every individual labeled region,
with unsupported regions excluded from background mining.

The locator and visual weights are frozen. The ranker uses the
same 185 training and 45 validation screenshots as round nine.
All 41 originals and the 38 archived list, detail, rendered, and
negative holdouts stay out of training and checkpoint selection.
The release gate and 12/14 Flipkart regression floor remain in force.
No phone apps were opened.

```sh
python scripts/benchmark_coupon_proposal_ranking.py LOCATOR.onnx VISUAL.pt fit ROUND9_DATA RANKER.pt
python scripts/benchmark_coupon_proposal_ranking.py LOCATOR.onnx VISUAL.pt score RANKER.pt HOLDOUT.json RESULTS.json
```

## Results

The ranker used 456 complete, 115 top-clipped, 118 bottom-clipped,
and 1,035 background training proposals. It selected epoch 31 of
40 by macro validation recall at the decision threshold.

| Check | Round nine | Round ten |
| --- | ---: | ---: |
| Paytm clip regions available before classification | 4/6 | 6/6 |
| Paytm clips correctly matched end to end | 0/6 | 3/6 |
| Paytm clips called complete | 4 | 2 |
| Older Amazon Pay clips correctly matched | 4/6 | 4/6 |
| Older Amazon Pay clips called complete | 2 | 2 |
| Amazon Pay detail panel | 0/1 | 1/1 |
| Original detail panels | 14/17 | 15/17 |
| Complete Flipkart cards | 12/14 | 11/14 |
| Non-coupon screens with a proposal | 5/8 | 4/8 |
| Original clips correctly matched | 30/46 | 35/46 |
| Original clips called complete | 3 | 1 |
| Original proposal precision | 77/123 | 79/126 |
| Independent suite proposal precision | 28/64 | 28/47 |

The Paytm geometry fix retained both bottom fragment hypotheses.
One reached the bottom-clipped classification threshold and the
other was ambiguous, with 0.15 bottom-clipped probability and no
class above 0.50. The two Paytm top fragments were still called
complete. The original form, file dialog, Battery Saver, and Timer
triggered proposals. The 12/14 Flipkart floor and release gate
failed. Android remains disabled.

The original corpus validator and its 11 unit tests, candidate
pipeline invariants, real fragment retention, merged-row ranking
fixture, and `git diff --check` passed. All scored images were
archived screenshots.

The ranker is `/private/tmp/ct-detector-round10/ranker.pt`, SHA-256
`f0ff2315dbe502527152a4f9b7d7ba21f45a0bb177225607c8bfd8d8511cd31e`.
The three per-screenshot reports, geometry-only report, and
pre-suppression diagnostic are in the same directory.

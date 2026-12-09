# Fresh Coupon Holdout Intake v1

This package defines how new coupon screenshots are captured, assigned, annotated,
sealed, and scored without turning the holdout into another tuning set.

The package is **not a holdout until `split-seal.json` is complete and its status is
`SEALED`**. Do not run any pipeline component on the images before sealing.

## Required groups

| Group | Minimum intake | Purpose |
| --- | ---: | --- |
| Detector/layout | 20 screenshots, at least 30 complete coupon targets, at least 5 zero-target controls | Measure coupon count and rectangle boundaries independently of OCR and parsing |
| Grid/store | 10–12 grid screenshots, at least 50 complete cards | Measure grid geometry and merchant selection without category, badge, payment, or button leakage |
| Redeem-code confusables | Exactly 18 code-bearing coupons | Measure literal code reading without guessing or normalization |
| No-code controls | 3 explicit no-code controls, plus 5 additional negatives recommended | Prove that the extractor does not invent a redeem code |

An image may belong to only one final-scoring group. If a capture is useful to more
than one investigation, duplicate its role in development data, not in this holdout.

## Directory ownership

- `capture-manifest.csv`: public image identity and provenance; no expected fields.
- `public-manifests/`: inputs and permitted runtime metadata given to the runner.
- `private-oracle/`: expected rectangles and fields. Keep unavailable to developers,
  prompts, models, runtime code, and result-generation scripts.
- `split-seal.json`: freezes cutoff, exclusions, membership, and manifest hashes.

Store original images outside Git in access-controlled directories matching the
group names. The manifest must point to those immutable originals.

## Intake sequence

1. Set a capture cutoff timestamp. Only screenshots captured after the cutoff qualify.
2. Exclude the existing 65-image corpus and every image used in prior detector, OCR,
   parser, redeem-code, prompt, or policy experiments.
3. Preserve the original PNG. Do not crop, resize, recompress, enhance, rotate, or mark it.
4. Assign an opaque `input_id`; filenames must not reveal brand, coupon count, or truth.
5. Record file SHA-256, decoded-pixel SHA-256, dimensions, capture time, and source device.
6. Assign each input to exactly one group before any pipeline execution.
7. Fill public manifests and private annotation sheets independently.
8. Have two annotators label each target without seeing pipeline output. A third person
   adjudicates every disagreement and records it in `adjudication-log.csv`.
9. Hash every manifest and oracle file, record the hashes in `split-seal.json`, set the
   status to `SEALED`, and make the package read-only.
10. Run once, freeze raw outputs, and only then expose the private oracle to the scorer.

Any image viewed by a developer or used to change code becomes `DEVELOPMENT` and must
be replaced before final promotion.

## Exposure labels

| Label | Meaning | Counts for final promotion? |
| --- | --- | --- |
| `FULLY_UNSEEN` | Never used for detector, OCR, field scoring, prompt work, or rule design | Yes |
| `LINE_LEVEL_FRESH` | Never scored line by line, but exposed to detector or field scoring | No; component diagnostic only |
| `FIELD_EXPOSED` | Expected fields or field-level results were previously examined | No |
| `DETECTOR_EXPOSED` | Used in detector/layout work | No |
| `DEVELOPMENT` | Used to design, debug, or tune a change | No |

Do not call `LINE_LEVEL_FRESH` fully unseen. Record all applicable prior exposure in
`prior_exposure_notes`.

## Detector/layout contract

Capture a mix of single, double, multiple, repeated-grid, standalone-card, and
full-detail-sheet layouts. Include thick and faint boundaries, edge-adjacent cards,
complete and partially visible cards in the same screenshot, foreground/background
variation, and screenshots containing no coupon.

Annotate every visible coupon-like target. A target is:

- `SAVE`: all four coupon boundaries and the complete coupon content are visible.
- `FAIL_ALLOWED`: partial, clipped, occluded, or otherwise unsupported. No special
  rejection heuristic is required; it may fail naturally.
- `IGNORE`: not a coupon target, with a recorded reason.

Score coupon count, one-to-one target matching, rectangle coverage, and stray trusted
detections. Do not use OCR or field correctness to alter geometry truth.

## Grid/store contract

The expected store is the merchant or provider only:

- `amazon.in Automotive` has store `amazon.in`; `Automotive` is a category.
- `Google Play Gift Card` has store `Google Play`; `Gift Card` is a product.
- A visible logo-only merchant remains the oracle truth. If OCR cannot read it, a null
  output is unresolved, not exact and not wrong.
- Badges, payment instructions, category labels, and action controls are never stores.
  They belong in negative fixtures; production selection must use generic layout and
  text-role evidence, not a banned-phrase list.

A grid record may be admitted only when it has a supported store or a supported redeem
code. Null store plus null code blocks admission even if description or expiry is valid.

Grid proposals must pass the same closure proof as non-grid proposals. Stray grid
proposals on non-grid controls must emit no saved record.

## Redeem-code confusable contract

Collect exactly 18 code-bearing coupons, disjoint from the prior frozen 15-image code
benchmark and every policy-search input. Across the 18 expected codes include at least:

- 5 codes containing uppercase `O`;
- 5 codes containing digit `0`;
- 6 codes collectively covering other confusable pairs such as `I/1`, `S/5`, `B/8`,
  and `Z/2`.

The oracle is the literal visible code, including case and punctuation. Score exact,
case-sensitive equality. Do not normalize, autocorrect, infer, or guess a glyph. When
the visible evidence conflicts or is insufficient, the safe output is unresolved.

## No-code controls

Use two distinct truths:

- `EXPLICIT_NO_CODE`: the coupon explicitly states that no code is required, or a
  verified product flow proves no code exists. Expected output is null.
- `NO_LABEL_UNKNOWN`: no code label is visible, but absence cannot be proven. Expected
  outcome is unresolved, not a confirmed null.

Include confusing non-code strings such as order IDs, dates, amounts, terms references,
button labels, and merchant IDs so the parser must rely on code-role evidence.

## Annotation rules

- Coordinates use original-image pixels: left/top inclusive, right/bottom exclusive.
- Visible wording is transcribed exactly. Do not calculate expiry dates.
- Use empty CSV cells only where the schema permits absence; use enumerated status fields
  to distinguish absent, unreadable, ambiguous, and not applicable.
- Annotators must not see model output. Scorers must not edit annotations.
- Every adjudicated change records old values, final values, reason, and adjudicator.

## Promotion gate

Final promotion requires a separately sealed `FULLY_UNSEEN` run with:

1. zero wrong non-null values for store, description, expiry information, and redeem code;
2. unsupported or conflicting cases unresolved rather than guessed;
3. supported store or supported redeem code on every admitted grid record;
4. the same closure standard for grid and non-grid proposals;
5. zero saved records from stray detections and no-code controls; and
6. frozen raw output scored without changing code, prompts, thresholds, or annotations.

If the gate fails, move the failed inputs into development data. Fix the component, then
capture and seal a new replacement holdout; never rerun the same holdout as fresh proof.

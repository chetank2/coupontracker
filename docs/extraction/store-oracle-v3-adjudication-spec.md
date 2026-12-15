# Store Oracle v3 Adjudication Specification

Status: **PREPARED, NOT APPLIED**

This document defines the store-name truth and scoring contract for the next
oracle revision. It does not authorize changing
`.claude/local-evidence/headless-oracle-v1/oracle-v2-adjudicated.json`, creating
an oracle v3 file, changing parser behavior, or reopening repeated-grid
admission.

Oracle v3 adjudication may begin only after the reconciled repeated-grid
description rescore exists and its source commit, candidate set, inputs, and
results are frozen. Until then, oracle v2 remains the active oracle and
repeated-grid candidates remain `MEASURE_ONLY`.

## 1. Normative store definition

`store_name` is the exact visible identity of the merchant or service provider
responsible for the coupon or offer.

It is not:

- a product, category, department, or offer description;
- a gift-card or recharge-code product type;
- a badge, membership tier, payment instruction, expiry label, rating, or
  action control; or
- text borrowed from an adjacent coupon or inferred from corpus knowledge.

Examples:

| Visible lockup or text | Oracle `store_name` | Reason |
| --- | --- | --- |
| `amazon.in Automotive` | `amazon.in` | `Automotive` is a category. |
| `amazon.in Home & Kitchen` | `amazon.in` | `Home & Kitchen` is a category. |
| `amazon.in amazonfresh` | `amazon.in` | The suffix describes the offered product/service surface unless visual adjudication proves an independently presented provider. |
| `Google Play Gift Card` | `Google Play` | `Gift Card` is a product type. |
| `Google Play Recharge Code` | `Google Play` | `Recharge Code` is a product type. |

These examples define semantic decisions, not string-rewrite rules. Production
or adjudication logic must not remove a suffix merely because a string starts
with `amazon.in` or ends with `Gift Card`.

## 2. Primary merchant and co-branding

The adjudicator must inspect the candidate crop itself and identify the
visually primary merchant/provider mark.

For a lockup containing two possible identities, such as `amazon.in JioHotstar`
or `amazon.in SONY LIV`:

1. Record the visible marks independently.
2. Determine whether the second mark is a product/category attached to the
   primary merchant or an independently presented provider.
3. Use only the primary merchant/provider as `store_name`.
4. Mark the case `COBRAND_REQUIRES_ADJUDICATION` when the visual hierarchy does
   not establish a single primary provider.
5. Do not resolve the case using OCR order, filename, neighboring cards, known
   brand lists, or a prefix/suffix rule.

An unresolved co-brand disagreement must remain open; it must not be converted
to a convenient label to improve the score.

## 3. Visible truth versus readable evidence

The oracle records **visible truth**, not what an OCR engine happened to read.

- If a merchant is visibly present as a logo or stylized mark, retain its exact
  visible merchant identity in the oracle even when neither OCR engine reads
  it.
- If no merchant/provider identity is visibly present in the owned crop, the
  oracle store value is `null` with reason `NO_VISIBLE_MERCHANT`.
- OCR failure must never cause a visible oracle merchant to be relabelled
  `null`.

Pipeline scoring is different from oracle truth:

- an exact supported output is `EXACT`;
- a non-null but incorrect or unsupported output is `WRONG`; and
- a null output for a visible oracle merchant is `UNRESOLVED`, not `EXACT` and
  not `WRONG`.

The score report must preserve these three states. It must not collapse
`UNRESOLVED` into either success or error.

## 4. Evidence required for a non-null pipeline store

A pipeline store value is supported only when it maps to contiguous visible
evidence owned by the same candidate crop. The evidence record must identify
the OCR engine result and line/span identity used by the selector.

The selector may normalize harmless presentation differences already allowed
by the field contract, but it must not:

- reconstruct a missing logo or merchant from a category;
- use a merchant dictionary, filename, screenshot index, coordinate template,
  neighboring card, or corpus-specific lookup;
- join unrelated text blocks to manufacture a merchant name; or
- use Gemma or another model to introduce text absent from owned visual/OCR
  evidence.

When the visible merchant cannot be supported by owned OCR evidence, pipeline
output must be null and score `UNRESOLVED`.

## 5. Structural exclusions

Store selection must exclude non-merchant roles using layout, line geometry,
typography, grouping, and relation to the offer—not a hardcoded banned-phrase
list.

Negative fixtures must cover action controls, badges, payment instructions,
expiry/detail rows, ratings, offer amounts, and category/product captions.
Examples such as `Collect Now`, `JUST FOR PRIME`, `USING ANY UPI`, and
`Details` belong in test data only; they must not become production string
exceptions.

## 6. Save-admission consequence

A candidate may not be saved when both of these fields are null or unsupported:

- `store_name`
- `redeem_code`

A correct description and expiry alone are insufficient for save admission.
Equivalently:

```text
identity_anchor_supported = supported_store OR supported_redeem_code
save_allowed requires identity_anchor_supported
```

This is only one necessary admission condition. It does not override crop
ownership, surface closure, exact-field evidence, safe-failure, or any other
automatic-save gate.

## 7. Oracle v3 adjudication procedure

After the reconciled grid rescore is sealed:

1. Freeze the source branch and commit, input/oracle hashes, repeated-grid
   candidate manifest, crop bounds, and rescore artifacts.
2. Derive a proposed v3 file from the sealed v2 oracle without changing v2.
3. Have two annotators independently inspect the original owned crop, blinded
   to pipeline output and the other annotator's decision.
4. For every affected candidate, record:
   - candidate identity and owned bounds;
   - all visible merchant/provider marks;
   - any adjacent product/category text;
   - proposed exact `store_name`;
   - reason code;
   - ambiguity status; and
   - a short visual rationale.
5. Adjudicate disagreements from the crop image. Do not decide by majority,
   current parser output, or expected score impact.
6. Change only `store_name` and its store-adjudication metadata. Freeze
   description, expiry, code, visibility, action, topology, and bounds.
7. Produce a candidate-by-candidate v2-to-v3 diff and separately report any
   schema-only changes.
8. Independently verify candidate count, identities, bounds, unchanged fields,
   source hashes, and zero open disputes.
9. Seal the resulting oracle v3 and adjudication log before running or changing
   the store selector.

No bulk transformation such as stripping every `amazon.in` suffix is valid
adjudication.

## 8. Reason codes

Use one primary reason code per decision, with an optional secondary code:

- `PRIMARY_MERCHANT_MARK`
- `PRODUCT_SUFFIX_REMOVED`
- `CATEGORY_SUFFIX_REMOVED`
- `VISIBLE_LOGO_RETAINED`
- `INDEPENDENT_PROVIDER_MARK`
- `NO_VISIBLE_MERCHANT`
- `COBRAND_REQUIRES_ADJUDICATION`

`COBRAND_REQUIRES_ADJUDICATION` cannot appear in a sealed oracle with an open
decision. The adjudication log may retain it as the original disagreement
reason after the final decision is recorded.

## 9. Exact scoring contract

The sealed v3 oracle must provide one exact expected store value or `null` per
candidate. Scoring remains exact and case-sensitive after only the globally
documented normalization already shared by all fields. The evaluator must not
accept multiple aliases for one candidate.

The report must separately count:

- exact non-null stores;
- wrong non-null stores;
- unresolved stores where visible oracle truth exists;
- correct null stores where no merchant is visible; and
- save-blocked candidates where both store and redeem code lack support.

## 10. Gates after oracle v3 is sealed

Oracle v3 does not itself authorize repeated-grid admission. Store-selector and
grid-admission work must still prove:

- zero wrong non-null store values on the sealed repeated-grid set;
- every non-null store has same-crop evidence identity;
- unreadable visible merchants remain unresolved;
- categories, product text, badges, payment text, expiry rows, ratings, and
  action controls are never selected as stores;
- null store plus null redeem code blocks saving;
- deterministic results across the required repeated runs;
- no cross-card contamination; and
- the same rules pass a fresh labelled holdout not used to design them.

Repeated-grid admission remains `MEASURE_ONLY` until the complete admission
contract—not only this store contract—passes.


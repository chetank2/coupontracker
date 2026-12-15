# Shortcut Audit Template

Complete this before changing code. Answer with `pass`, `risk`, or `blocked`.

```text
Task:
Selected agent:
Files under consideration:

Crop-first:
  Does the plan preserve active coupon/card/modal crop before final fields?
  Evidence:

OCR exact text:
  Does the plan keep OCR or visible text as authority for exact codes/dates?
  Evidence:

VLM role:
  Does the plan limit VLM/model output to layout, ownership, states, labels, or
  cleanup suggestions unless validator evidence supports final fields?
  Evidence:

Validator trust:
  Does the plan keep validator/scorer as the save/review boundary?
  Evidence:

Hardcoding:
  Brand names, merchant names, exact phrases, fixed crop percentages, regex
  piles, magic thresholds, model-output workarounds, timeout tuning:
  Finding:

Ownership:
  Does business behavior belong in a use case, extraction policy, parser,
  merge policy, validator, repository, worker, or UI state owner?
  Finding:

Regression proof:
  What focused test, fixture, script, or manual/device evidence will prove it?

Decision:
  Proceed / revise plan / block.
```

Block the change when the plan depends on hidden brand patches, fake final
values, full-screen field extraction after a crop is available, or trusted model
fields without evidence.

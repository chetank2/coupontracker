# Evidence Packet Template

Use this before and after implementation. Keep it specific and cite files,
tests, logs, screenshots, or device/database observations.

```text
Goal:
Selected agent:
Customer/user impact:
Release blocker status:
Product spec:
Knowledge-base sources read:
Entrypoints traced:
Current behavior observed:
Failure or gap:
Ideal-flow comparison:
  Layout ownership:
  Crop-first behavior:
  OCR exact-text evidence:
  VLM/state role:
  Merge policy:
  Validation/scoring:
  Save/review boundary:
First-loss/root-cause gate:
  First failing stage:
  Direct root cause:
  Evidence for root cause:
  Rejected alternate causes:
  Why fix belongs at this layer:
Evidence before change:
Files changed:
Why each file is in scope:
Tests or checks added:
Evidence after change:
Artifact links:
Rollback evidence:
Post-release monitoring:
Validation commands:
Validation results:
Owner signoff:
Unverified claims:
Remaining risk:
```

Rules:

- Do not claim a behavior is fixed without a test, trace, log, fixture, or code
  path reference.
- Do not implement a downstream extraction, VLM, OCR, merge, validation, UI, or
  worker patch until the first-loss/root-cause gate is complete.
- If the task is UI/device-visible and the phone may be stale, include install
  or package metadata evidence.
- If the change is documentation-only, evidence can be source inspection plus
  `python3 scripts/check_agent_framework.py` and `git diff --check`.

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
Product Intake provenance and eight-field check:
Bounded assumptions or material intake blockers:
MCP status and fallback:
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
Pre-edit branch and HEAD:
Pre-edit git status --short:
Pre-edit full unstaged diff identity:
Pre-edit full staged diff identity:
Files changed:
Why each file is in scope:
Tests or checks added:
Evidence after change:
Artifact links:
Rollback evidence:
Post-release monitoring:
Validation commands:
Validation results:
Pre-staging identity comparison and drift:
Exact task commit and clean-worktree proof:
Primary worktree preserved without clean/reset/stash:
Owner signoff:
Unverified claims:
Remaining risk:
Instruction/doc/test/runtime conflicts and disposition:
KB update required YES/NO, reason, and target:
Postmortem required YES/NO, reason, and target:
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
- Developer pre-commit tests validate the accepted implementation worktree but
  do not satisfy Tester's exact-commit proof. When primary dirt can affect a
  required check, Tester uses an orchestrator-provided clean worktree at the
  exact task commit or reports `PARTIAL`/`BLOCKED`.

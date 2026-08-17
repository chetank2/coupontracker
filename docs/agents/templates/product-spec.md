# Product Spec Template

Use this before implementation when a task changes user-visible behavior,
release behavior, extraction trust, persistence, or workflow ownership.

```text
Title:
Owner:
Date:
Product Intake provenance:
User problem:
User-visible outcome:
Primary user/workflow:
Severity or business value:
User story:
In scope:
Non-goals:
Impacted surfaces:
UX states:
Data or architecture impact:
Evidence/analytics needed:
Acceptance criteria:
Acceptance tests:
Risk class:
Release target:
Rollout or release plan:
Rollback or containment:
Open questions:
Bounded assumptions for non-material gaps:
Materially missing intake that blocks work:
```

Rules:

- Acceptance criteria must be observable from tests, logs, screenshots, device
  behavior, database rows, or release artifacts.
- Keep non-goals explicit so agents do not expand into unrelated refactors.
- If the task is a bug, link the evidence packet or postmortem.
- Planner confirms the orchestrator supplied all eight workflow intake fields:
  user problem, user-visible outcome, primary user/workflow, acceptance
  criteria, non-goals, risk class, release target, and rollback/containment.
  Record a bounded assumption for a non-material gap; block when a gap could
  materially change behavior, scope, evidence, commit, rollout, or release.

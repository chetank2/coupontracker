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
Risk rationale:
Release target:
Rollout or release plan:
Rollback or containment:
Persisted spec path and revision:
Repository and remote:
Starting branch and exact base SHA:
Working branch and target base branch:
Publication requested: YES / NO
Publication authorization state/source/exact scope:
PR title/body/draft state/labels/linked issue:
Required CI checks and policy source:
Required reviewers/code owners and review policy:
Merge method and eligibility:
Merge authorization state/source/exact scope:
Post-merge verification owner/plan:
Branch cleanup: PRESERVE unless separately authorized
Open questions:
Bounded assumptions for non-material gaps:
Materially missing intake that blocks work:
```

Rules:

- Acceptance criteria must be observable from tests, logs, screenshots, device
  behavior, database rows, or release artifacts.
- Keep non-goals explicit so agents do not expand into unrelated refactors.
- If the task is a bug, link the evidence packet or postmortem.
- Persist this spec for MEDIUM/HIGH/CRITICAL risk and before any publication,
  PR, merge, release, migration, security/data-impact, extraction-trust, or
  destructive delivery. LOW local-only work may remain in the accepted packet
  until publication is requested.
- Publication and merge authorization are separate. Credentials, a local
  commit, green CI, or approval do not grant either permission.
- Planner confirms the orchestrator supplied all eight workflow intake fields:
  user problem, user-visible outcome, primary user/workflow, acceptance
  criteria, non-goals, risk class, release target, and rollback/containment.
  Record a bounded assumption for a non-material gap; block when a gap could
  materially change behavior, scope, evidence, commit, rollout, or release.

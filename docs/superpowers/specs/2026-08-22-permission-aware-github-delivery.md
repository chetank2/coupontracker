# Permission-Aware GitHub Delivery For Project Agents

Date: 2026-08-22
Owner: CouponTracker orchestrator
Product Intake provenance: accepted user request and orchestrator-accepted Planner packet
Risk class: MEDIUM — this changes repository delivery governance and future external mutation authority, but this implementation itself is local-only.

## Problem And Outcome

User problem: The project-agent workflow stops after local exact-commit
verification because the orchestration boundary owns no persisted product-spec
gate or permission-aware branch, push, pull-request, CI/review, merge, and
post-merge lifecycle.

User-visible outcome: future CouponTracker tasks can progress from a verified
local commit to GitHub delivery through explicit, auditable phase gates without
mistaking credentials, implementation approval, publication, or green CI for
merge permission.

Primary user/workflow: the repository orchestrator coordinating Planner,
Developer, Tester, and the user or delegated repository authority.

## Scope

In scope:

- a canonical GitHub delivery contract;
- risk-based persisted product-spec requirements;
- Planner branch/base/PR/CI/review/merge/post-merge planning;
- Developer local branch and commit ownership plus gated push/PR mutation;
- Tester pre-publication, PR/CI/review, and post-merge phases;
- separate publication, merge, and cleanup authorization;
- orchestrator lifecycle accountability; and
- static validation of the cross-file governance contract.

Non-goals:

- Android runtime, extraction, tests, fixtures, corpus, Gradle, or manifest work;
- changing the canonical extraction architecture contract;
- GitHub Actions, repository settings, branch protection, or `.github/**`;
- fetching, pushing, opening/updating a PR, merging, or deleting branches in
  this task;
- amending or otherwise rewriting commit `45d397a2114a82e0bbab4bc1b6a3bb3b87c7fc6e`.

## Delivery Design

The lifecycle is:

```text
persisted product intent when risk/publication requires it
-> Planner delivery packet
-> orchestrator acceptance
-> Developer local branch/change/checks/commit
-> Tester pre-publication verification
-> explicit publication authorization
-> Developer push and PR create/update
-> Tester PR/CI/review verification
-> explicit merge authorization
-> authorized merge actor
-> Tester post-merge verification
-> orchestrator closes or contains remaining risk
```

Authorization is target-specific and one phase wide. Credentials and prior
implementation authority are not consent. A changed commit, branch, base, PR,
merge method, or materially changed spec invalidates the applicable approval.
Force-push, history rewrite, check bypass, branch-protection changes, review
dismissal, and branch deletion remain prohibited by default.

Risk-based persistence:

- LOW local-only work may keep the complete Product Intake in its accepted
  Planner packet.
- MEDIUM/HIGH/CRITICAL work, and all work intended for publication, merge,
  release, migration, security/data impact, extraction trust, or destructive
  behavior, must cite a persisted product spec before progressing.
- Any LOW task must be persisted before publication is requested.

## Acceptance Criteria

1. Root guidance, role TOMLs, workflow, README, testing contract, templates, and
   validator route GitHub delivery detail to one canonical contract.
2. Planner must plan product-spec identity, risk, repository/remote,
   starting/base/working branches, PR, CI, reviews, merge, rollback, cleanup,
   and post-merge proof.
3. Developer may create a local task commit under the existing gate, but may
   push or create/update a PR only after exact-commit pre-publication Tester
   `READY` and explicit publication authorization.
4. Publication never authorizes merge. Merge requires PR/CI/review Tester
   `READY` plus separate explicit authorization for exact PR/head/base/method.
5. Tester has distinct pre-publication, PR/CI/review, and post-merge evidence
   phases and never mutates Git/GitHub state.
6. Force-push, history rewrite, bypasses, and branch deletion remain prohibited
   by default.
7. This task performs no remote action and leaves Android/extraction behavior
   untouched.
8. `python3 scripts/check_agent_framework.py`, independent TOML parsing,
   `git diff --check`, staged manifest review, staged diff review, and
   `git diff --cached --check` pass for the accepted local commit.

## Current Task Delivery Plan

Repository/remote: local checkout only; remote state deliberately not queried.
Starting branch: `feature/qwen-multi-coupon-extraction`.
Starting base SHA: `45d397a2114a82e0bbab4bc1b6a3bb3b87c7fc6e`.
Working branch: reuse the current local branch for this accepted framework-only task.
Target base branch: not applicable because publication is not requested.
PR intent: none for this task.
Required CI/reviews: not run and not claimed; remote phases are out of scope.
Publication authorization: NOT GRANTED.
Merge authorization: NOT GRANTED.
Post-merge verification: not applicable unless a later accepted task publishes
and merges the exact change.
Rollback/containment: revert the task commit in a separately authorized local
change; until publication, the change is contained to this checkout.
Cleanup policy: preserve every local and remote branch.

## Remaining Risk

Static checks prove repository contract coherence, not GitHub configuration or
live permissions. The first future publication must validate actual remote,
branch-protection, CI, reviewer, and merge-policy state without weakening any
gate when those facts differ from this framework.

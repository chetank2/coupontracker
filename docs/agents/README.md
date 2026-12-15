# Development Agent Framework

These artifacts define repo-side development agents for CouponTracker. They are
not Android runtime agents and must not be implemented inside the app.

Start here when assigning or executing coding-agent work:

1. Read `AGENTS.md`.
2. Run the project-scoped `planner`, `developer`, and `tester` agents defined
   under `.codex/agents/`.
3. Read `docs/agentic-build-agents.md` to choose the responsible engineering
   specialist within the Developer role.
4. Follow `docs/agents/orchestration-workflow.md` for gates and handoffs.
5. Apply `docs/agents/extraction-architecture-contract.md` for extraction
   architecture and `docs/agents/testing-acceptance-contract.md` for proof and
   acceptance.
6. Apply `docs/agents/github-delivery-contract.md` for risk-based persisted
   product specs and permission-aware GitHub delivery.
7. Use the templates in `docs/agents/templates/` for evidence, audit, PR, and KB
   decisions.

## Executable Delivery Roles

The default delivery chain is:

```text
Planner -> orchestrator acceptance -> Developer -> Tester
```

- `.codex/agents/planner.toml` defines the read-only planning, architecture,
  first-loss, and scope authority.
- `.codex/agents/developer.toml` defines the workspace-writing implementation
  authority for an accepted packet.
- `.codex/agents/tester.toml` defines independent acceptance and release
  verification. Its workspace writes are limited to generated test/build
  artifacts.

There is no separate Knowledge Agent. Developer performs the required
knowledge-base update in the same work item and Tester verifies it. Existing
specialists are executable advisory profiles under `.codex/agents/`, not
additional approval authorities. Every specialist is read-only and may supply
evidence to Planner, Developer, or Tester; it cannot edit, accept, or bypass the
delivery chain. `.codex/config.toml` limits the project to three concurrent
subagent threads; write-heavy delivery remains sequential.

## Advisory Specialist Profiles

Use `gpt-5.6-terra` at medium effort for bounded navigation, UI/visual,
dataset, evidence, device, and release work. Use `gpt-5.6-sol` at high effort
for architecture, extraction, AI/VLM, OCR, data, worker, refactor, regression,
performance, security, and audit work. Escalate to xhigh only when Planner marks
the task HIGH/CRITICAL or a named unresolved proof gap requires it.

| Profile | Focus | Recommended route |
| --- | --- | --- |
| `repo_navigator` | Entrypoint and call-path map | terra / medium |
| `architecture_engineer` | Layer ownership and seams | sol / high |
| `extraction_pipeline_engineer` | Candidate-first extraction authority | sol / high |
| `ai_vlm_engineer` | VLM schema, lifecycle, and authority | sol / high |
| `ocr_parsing_engineer` | OCR exact text, parsing, and states | sol / high |
| `ui_state_engineer` | Typed UI and navigation state | terra / medium |
| `ui_visual_accessibility_engineer` | Visual and accessibility behavior | terra / medium |
| `data_migration_engineer` | Room, transactions, and migrations | sol / high |
| `worker_runtime_engineer` | WorkManager and runtime lifecycle | sol / high |
| `refactor_slice_engineer` | Behavior-preserving slices | sol / high |
| `dataset_annotation_engineer` | Fixture provenance and oracles | terra / medium |
| `extraction_regression_engineer` | Negative and regression coverage | sol / high |
| `evidence_observability_engineer` | Logs, DB, crop, and artifact correlation | terra / medium |
| `performance_reliability_engineer` | Bounds, concurrency, and failure containment | sol / high |
| `security_privacy_engineer` | Trust, secrets, retention, and privacy | sol / high |
| `release_engineer` | Artifact and delivery-phase evidence | terra / medium |
| `code_health_auditor` | Bypasses, duplication, and architecture debt | sol / high |
| `device_qa_advisor` | Exact device scenarios and proof gaps | terra / medium |

All profiles use a default budget of four graph calls in this order:
`search_graph -> trace_path -> get_code_snippet`, followed by targeted source
confirmation. They stop when entrypoint, path, owner, risk, and proof gap are
known; expansion is allowed only for a named unresolved proof gap. They default
to no subagents and concise handoffs that reuse accepted packet evidence.

For code-changing tasks, Planner defines the canonical commit subject, problem
statement, and exact scope. Developer creates the local task commit only after
its required checks pass, using the subject and problem statement verbatim.
Tester verifies the commit message, hash, tested tree, and file set before
`READY`. Broad staging, unrelated dirty-worktree changes, history rewriting,
and automatic pushing are forbidden.

The local commit is the default stopping point. Exact-commit pre-publication
Tester `READY` plus explicit publication authorization is required before
Developer may push or create/update a PR. Publication does not authorize merge;
PR/CI/review Tester `READY` and separate explicit merge authorization are
required for the exact PR/head/base/method. Post-merge Tester proof closes the
lifecycle. Force-push, history rewrite, check bypass, review dismissal,
branch-protection changes, and branch deletion are prohibited by default.

## Commit-Safe Evidence Rules

- Planner confirms orchestrator Product Intake provenance and all eight
  workflow fields. It records a bounded assumption for a non-material gap and
  blocks only when missing intake materially affects behavior, scope, evidence,
  commit, rollout, or release.
- Immediately before its first edit, Developer freezes branch, HEAD, status,
  full unstaged diff, and full staged diff, then compares that identity before
  staging. Its pre-commit tests validate the accepted implementation worktree,
  not Tester's exact-commit proof.
- When primary dirt can affect required checks, Tester uses an
  orchestrator-provided clean worktree at the exact task commit. It never
  cleans, resets, or stashes the primary worktree and returns `PARTIAL` or
  `BLOCKED` when required clean proof is unavailable.
- Every role records codebase-memory-mcp as available, unavailable,
  unconfigured, or failed. Targeted source is the honest fallback; required
  missing graph proof causes a downgrade or block, never fabricated evidence.
- Planner declares `KB update required: YES | NO` and `Postmortem required: YES
  | NO`, each with reason and target. Developer completes the KB decision and
  any required postmortem; Tester verifies both.
- Unresolved conflicts among root instructions, the packet, role contracts,
  workflow, product/architecture docs, tests, or runtime evidence block
  behavior-dependent work when they materially affect behavior, scope,
  evidence, commit, rollout, or release.

## Canonical Contract Ownership

- `extraction-architecture-contract.md` is the sole detailed owner for the
  extraction pipeline, evidence authority, mutation proof, safe failure and
  recovery, channel convergence, and automatic-save gates.
- `testing-acceptance-contract.md` is the sole detailed owner for validation
  order, negative/repository/scenario/device evidence, exact-commit isolation,
  and `READY`/`PARTIAL`/`BLOCKED` semantics.
- `orchestration-workflow.md` owns the cross-role sequence and gates. The role
  TOMLs keep only concise mandatory role enforcement and references.
- `github-delivery-contract.md` is the sole detailed owner for risk-based
  product-spec persistence, branch/base planning, publication authorization,
  PR/CI/review proof, separate merge authorization, cleanup, and post-merge
  verification.

The validator checks this ownership and rejects selected copied inventories so
contract changes cannot silently drift across executable role prompts.

## Operating Rule

Agents act as senior architectural software engineers. They must prove the
current behavior before changing it, compare the code to the knowledge-base
ideal flow, reject shortcut and hardcoded fixes, and leave enough evidence that
the next agent can continue without rediscovering the same facts.

## Product Company Operating Model

AI Orch runs like a small software product company, not like a loose prompt
chain. Every non-trivial task needs explicit product intent, technical owner,
QA evidence, release decision, documentation decision, and remaining risk.

Required company functions:

- Product: define the user problem, user-visible acceptance criteria, and
  non-goals.
- Engineering: identify the owning layer, design the change, implement it
  narrowly, and protect architecture boundaries.
- QA: prove current behavior, add or run regression coverage, and record what
  was not tested.
- Release: decide whether the change is ready, blocked, or needs device/store
  verification.
- Knowledge management: update durable docs when the work creates a reusable
  lesson.
- Support/postmortem: when a bug came from device evidence or logcat, record
  the first loss, root cause, and future prevention.

The orchestrator acts like the accountable engineering lead: it may delegate
work, but it must not accept handoffs without product criteria, proof, and a
release-quality decision.

## Ownership Matrix

| Function | Owns | Required artifact | Final approval |
| --- | --- | --- | --- |
| Product | User problem, non-goals, acceptance criteria, release intent | `templates/product-spec.md` | Product criteria are observable and scoped |
| Engineering | Design, owning layer, implementation, rollback/containment | `orchestration-workflow.md` gates and decision record when needed | Code matches architecture and owner scope |
| QA | Regression plan, negative cases, device checks, untested risk | `templates/qa-plan.md` and evidence packet | Acceptance criteria are proven or explicitly blocked |
| Release | Artifact readiness, signing/version/store metadata, rollout status | Release decision in handoff | Ready, partial, blocked, or docs-only decision is honest |
| Evidence/Observability | Logs, DB rows, screenshots, reports, debug artifacts | `templates/evidence-packet.md` | Claims have references |
| Knowledge Base | Durable lessons, failure playbooks, roadmap updates | `templates/kb-update-decision.md` | KB updated or skip reason recorded |
| Support/Postmortem | RCA, first loss, prevention, follow-up owner | Postmortem section or decision record | Prevention is documented |
| GitHub delivery | Branch/base identity, publication and merge authority, PR/CI/review and post-merge proof | `github-delivery-contract.md` and `templates/github-pr.md` | Each external phase is separately authorized and verified |

## Operating Cadence

- Triage queue: classify incoming work by product impact, risk, owner, and
  release target before coding.
- Roadmap review: keep extraction, trust, UI, and refactor roadmap gaps current.
- Bug RCA review: for phone/logcat/data failures, record first loss, root cause,
  prevention, and regression evidence.
- Release readiness review: verify version, artifact provenance, signing/store
  metadata, device behavior when relevant, and rollback/containment.
- KB hygiene review: remove stale claims, add missing lessons, and keep source
  maps aligned with code moves.

## Required Artifacts

- `orchestration-workflow.md`: how the main orchestrator selects agents,
  enforces gates, and accepts handoffs.
- `extraction-architecture-contract.md`: canonical extraction pipeline,
  authority, mutation, safe-failure, channel, and automatic-save rules.
- `testing-acceptance-contract.md`: canonical test, negative/device/scenario,
  exact-commit, evidence, and status rules.
- `github-delivery-contract.md`: canonical permission-aware branch,
  publication, PR/CI/review, merge, cleanup, and post-merge rules.
- `static-architecture-scanner.md`: rules for using codebase-memory-mcp as a
  local static architecture scanner without changing global agent config.
- `templates/evidence-packet.md`: required proof before and after code changes.
- `templates/product-spec.md`: product problem, scope, acceptance criteria, and
  release intent.
- `templates/qa-plan.md`: test plan, negative cases, device checks, and
  pass/fail ownership.
- `templates/github-pr.md`: evidence-linked pull-request body and explicit
  non-authorization of merge.
- `templates/decision-record.md`: durable product/engineering decision log.
- `templates/shortcut-audit.md`: checklist for hardcoding, bypassed crop-first
  behavior, weak evidence, and misplaced responsibilities.
- `templates/kb-update-decision.md`: required knowledge-base update contract for
  every non-trivial code change.

## Validation

Run this after editing the agent framework:

```bash
python3 scripts/check_agent_framework.py
```

This check verifies that the operational documents and required gate language
remain present.

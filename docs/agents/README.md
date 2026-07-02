# Development Agent Framework

These artifacts define repo-side development agents for CouponTracker. They are
not Android runtime agents and must not be implemented inside the app.

Start here when assigning or executing coding-agent work:

1. Read `AGENTS.md`.
2. Read `docs/agentic-build-agents.md` to choose the responsible specialist.
3. Follow `docs/agents/orchestration-workflow.md` for gates and handoffs.
4. Use the templates in `docs/agents/templates/` for evidence, audit, and KB
   decisions.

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
- `static-architecture-scanner.md`: rules for using codebase-memory-mcp as a
  local static architecture scanner without changing global agent config.
- `templates/evidence-packet.md`: required proof before and after code changes.
- `templates/product-spec.md`: product problem, scope, acceptance criteria, and
  release intent.
- `templates/qa-plan.md`: test plan, negative cases, device checks, and
  pass/fail ownership.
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

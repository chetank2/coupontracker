# CouponTracker Agent Guide

This repository is being refactored toward a layered Android architecture. Keep
changes small, behavior-preserving, and verified after each package move.

For development-agent roles that help build and repair this app from outside
the Android runtime, use `docs/agentic-build-agents.md`.

Canonical project-agent contracts:

- `docs/agents/extraction-architecture-contract.md` owns extraction pipeline,
  authority, safe-failure, channel, mutation, and automatic-save rules.
- `docs/agents/testing-acceptance-contract.md` owns test, negative-case,
  device/scenario, exact-commit, evidence, and Tester status rules.
- `docs/agents/github-delivery-contract.md` owns persisted product-spec risk
  gates and the branch, publication, PR/CI/review, merge, cleanup, and
  post-merge lifecycle.

Role TOMLs and workflow docs must reference these contracts instead of copying
their detailed inventories. If summaries conflict, the canonical contract owns
the detail unless a later accepted packet explicitly changes it.

## Orchestration Activation

For every non-trivial planning, code-change, bug-fix, migration, extraction,
worker, UI, or release task, the main thread is the orchestrator and must use
the project agents under `.codex/agents/` in this order:

```text
planner -> orchestrator acceptance -> developer -> tester
```

- `planner` is read-only and must prove the current path, first loss, root
  cause, ownership, scope, acceptance criteria, rollback, and required proof.
  It must confirm the orchestrator-provided Product Intake provenance and all
  eight required fields, recording bounded assumptions for non-material gaps
  and blocking only when a missing field materially changes scope or proof.
- `developer` is the only production-code writer. It may start only from an
  accepted Planner packet, owns the task-scoped local commit after its checks
  pass, and cannot approve its own release.
- `tester` independently verifies the exact change and returns exactly one of
  `READY`, `PARTIAL`, or `BLOCKED`. Its workspace writes are limited to
  generated test/build evidence; it must not edit source or expected results.

Run these roles sequentially when they concern the same change. Use parallel
agents only for independent read-only investigation. Tester defects return to
Developer when scope and root cause remain stable; changed cause, scope, target
layer, or rollout risk returns to Planner. The orchestrator must reject any
handoff that skips the gates in `docs/agents/orchestration-workflow.md`.

For code-changing tasks, Planner must provide a canonical commit subject,
canonical problem statement, exact commit scope, and the branch/base and
GitHub-delivery plan required by `docs/agents/github-delivery-contract.md`.
Developer must use the subject verbatim and include the problem statement
verbatim in the commit body. Developer must stage only explicit task-owned
files or separable hunks; never use broad staging in this dirty repository.
Tester must verify the commit hash, message, tested tree, and committed file set
before pre-publication `READY`. An inseparable mixture of task and pre-existing
user changes blocks the commit.

A local commit is the default stopping point. Developer may push or create or
update a pull request only after exact-commit pre-publication Tester `READY` and
explicit publication authorization for the named repository, remote, branch,
and commit. Publication never authorizes merge. Merge requires a later
PR/CI/review Tester `READY` and separate explicit merge authorization for the
exact PR, head SHA, base, and method. Credentials are not permission. Agents
must not amend, rebase, squash, force-push, bypass checks, change branch
protection, dismiss reviews, or delete branches by default.

Immediately before its first edit, Developer must freeze the branch, HEAD,
`git status --short`, full unstaged diff, and full staged diff. It must compare
that identity again before staging. Developer checks validate the accepted
implementation worktree; they do not satisfy Tester's exact-commit proof.
When primary-worktree dirt can affect a check, Tester must use an
orchestrator-provided clean worktree at the exact task commit. Tester must never
clean, reset, or stash the primary worktree and must return `PARTIAL` or
`BLOCKED` when required clean proof is unavailable.

All roles must record whether codebase-memory-mcp is available, unavailable,
unconfigured, or failed. They may use targeted source when graph discovery is
unavailable or insufficient, must never fabricate graph evidence, and must
downgrade or block when the accepted packet requires missing graph proof.

Unresolved conflicts among root instructions, the accepted packet, role
contracts, workflow, product/architecture docs, tests, or runtime evidence
block behavior-dependent implementation whenever they materially affect
behavior, scope, evidence, commit, rollout, or release.

The orchestrator must persist product intent according to risk before GitHub
delivery, retain the authorization and evidence ledger across pre-publication,
PR/CI/review, and post-merge phases, and never infer publication, merge, or
cleanup authority from an earlier phase.

## Architecture

Target package shape, not the current full package map:

```text
app/src/main/kotlin/com/example/coupontracker/
  ui/            Screens, fragments, UI state, navigation, viewmodels
  domain/        Use cases and future pure domain models/repository contracts
  data/          Room, repositories, mappers, preferences
  extraction/    Crop, OCR, rules, merge, pipeline, validation
  ai/            Future model management, cleanup, and verification adapters
  worker/        Target home for WorkManager jobs and enqueue helpers
```

Current important packages also include `llm/`, `ml/`, `ocr/`, `verification/`,
`di/`, `runtime/`, `util/`, `work/`, and `worker/`. The `ai/` package is a
future target; current model/AI code remains under `llm/`, `ml/`,
`extraction/model/`, and `verification/`. Current WorkManager code is split
between `worker/` and `work/`.

## Non-Negotiables

- Follow `docs/agents/extraction-architecture-contract.md` for every
  extraction-derived Coupon path. Preserve crop-first authority, typed safe
  failure, zero-write unsafe paths, and closed automatic-save gates.
- Do not move Room entities or DAOs without verifying schema/table names and
  migrations. Current Room code remains in `data/local` and `data/model` until
  a dedicated entity/domain split or `data/db` migration is implemented.
- Do not move legacy fragments without updating `nav_graph.xml` and Safe Args
  imports.
- Keep ViewModels thin. New business behavior belongs in `domain/usecase` or
  extraction pipeline classes.
- Keep AI cleanup separate from capture. Capture is OCR-first; model cleanup is
  explicit/background verification.
- Accepted product-owned manual create/edit, explicit user import, and
  migrations retain the scoped exemptions defined by the canonical extraction
  contract; those exemptions never weaken extraction guards.
- When code changes, update the knowledge base in the same work item. Record
  why the change was made, what failure or architecture gap it solves, how good
  the fix is, remaining risk, and tests/evidence. If a code change is purely
  mechanical and adds no durable lesson, state that explicitly in the handoff or
  final answer.

## Required Checks

Use Java 17 for Gradle:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

Also run:

```bash
git diff --check
```

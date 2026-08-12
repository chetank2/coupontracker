# CouponTracker Agent Guide

This repository is being refactored toward a layered Android architecture. Keep
changes small, behavior-preserving, and verified after each package move.

For development-agent roles that help build and repair this app from outside
the Android runtime, use `docs/agentic-build-agents.md`.

## Orchestration Activation

For every non-trivial planning, code-change, bug-fix, migration, extraction,
worker, UI, or release task, the main thread is the orchestrator and must use
the project agents under `.codex/agents/` in this order:

```text
planner -> orchestrator acceptance -> developer -> tester
```

- `planner` is read-only and must prove the current path, first loss, root
  cause, ownership, scope, acceptance criteria, rollback, and required proof.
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
canonical problem statement, and exact commit scope. Developer must use the
subject verbatim and include the problem statement verbatim in the commit body.
Developer must stage only explicit task-owned files or separable hunks; never
use broad staging in this dirty repository. Tester must verify the commit hash,
message, tested tree, and committed file set before `READY`. An inseparable
mixture of task and pre-existing user changes blocks the commit. Agents must not
amend, rewrite, push, or force-push unless the user explicitly requests it.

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

- Preserve crop-first extraction. Never send a multi-card screenshot directly
  into field extraction when a coupon-card crop is available.
- Do not move Room entities or DAOs without verifying schema/table names and
  migrations. Current Room code remains in `data/local` and `data/model` until
  a dedicated entity/domain split or `data/db` migration is implemented.
- Do not move legacy fragments without updating `nav_graph.xml` and Safe Args
  imports.
- Keep ViewModels thin. New business behavior belongs in `domain/usecase` or
  extraction pipeline classes.
- Keep AI cleanup separate from capture. Capture is OCR-first; model cleanup is
  explicit/background verification.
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

# Agent Orchestration Workflow

The main thread is the orchestrator. It chooses the agent, verifies gate output,
and refuses handoffs that lack evidence. Implementation agents make file edits.

## Default Agent Chain

Use the project-scoped custom agents in this order:

```text
planner -> orchestrator acceptance -> developer -> tester
```

Planner is read-only. Developer is the only production-code writer and cannot
approve its own release. Tester independently returns `READY`, `PARTIAL`, or
`BLOCKED`; its workspace writes are restricted to generated test/build evidence.
A failed test returns to Developer when the accepted root cause and scope remain
stable. Evidence that changes the root cause, scope, target layer, or rollout
risk returns to Planner before further edits. Do not run these roles as
competing writers.

For code-changing tasks, Planner also owns commit intent: one canonical subject,
one canonical problem statement, and an exact file/hunk scope. Developer owns
the local task commit after its implementation checks pass. Tester verifies the
commit and tested tree before `READY`. Committing does not transfer release
authority from Tester or accountability from the orchestrator.

AI Orch should run like a small software product company. The orchestrator is
accountable for product intent, engineering ownership, QA evidence, release
readiness, documentation, and postmortem learning. Delegation does not remove
that accountability.

## 1. Product Intake Gate

Before assigning implementation, the orchestrator must turn the request into a
small product brief:

```text
User problem:
User-visible outcome:
Primary user/workflow:
Acceptance criteria:
Non-goals:
Risk class:
Release target:
Rollback or containment plan:
```

The orchestrator must provide this Product Intake to Planner with provenance
(user request, issue/evidence packet, or an explicitly named orchestrator
decision). Planner must confirm the provenance and all eight fields. A
non-material gap may be covered by one explicit bounded assumption. Planner
must block only when missing intake could materially change behavior, scope,
evidence, commit, rollout, or release; it must not invent product intent.

Acceptance criteria must be observable from code, tests, logs, database rows,
screenshots, device behavior, or release artifacts. If the task is exploratory,
the release target is a decision/report rather than code.

## 2. Agent Intake

Before an implementation agent edits code, it must produce an intake note:

```text
Goal:
User-visible failure or requested change:
Selected agent:
Why this agent owns it:
Knowledge-base ideal flow checked:
Files/entrypoints inspected:
Evidence already available:
Missing evidence:
Planned validation:
MCP status: available | unavailable | unconfigured | failed
```

All roles must record codebase-memory-mcp status and any error. Use graph tools
in the configured order when available, then confirm in source. When the MCP is
unavailable, unconfigured, failed, stale, or insufficient, use targeted source
search and say so. Never fabricate graph evidence. If the accepted task
explicitly requires graph proof and it cannot be obtained, downgrade or block
the affected claim.

The selected agent must be one of the roles in `docs/agentic-build-agents.md`.
Use one primary agent unless the task crosses a clear boundary.

## 3. Engineering Ownership Gate

Before editing, assign one technical owner for the change and one reviewer role
for acceptance. The owner must state the layer they are allowed to change:

```text
Product owner:
Engineering owner:
Reviewer/QA owner:
Owned layer:
Files likely in scope:
Files explicitly out of scope:
Cross-functional handoff needed:
```

The orchestrator should reject changes that span product, UI, extraction,
persistence, worker, and release code without either a scoped owner split or a
written reason why one owner is safer.

## 4. Pre-Change Evidence Gate

No code change is accepted until the implementation agent records evidence from
the current system. Evidence can be code-path traces, failing tests, fixture
output, logs, database rows, screenshots, or current docs.

For extraction work, the evidence must compare the code to this ideal flow:

```text
full screenshot
-> layout ownership
-> crop active coupon/card/modal
-> crop OCR exact text
-> VLM field labels/states
-> merge
-> validation/scoring
-> save or review
```

The agent must explicitly say whether the bug or request touches crop routing,
OCR exact text, VLM layout/state labels, merge policy, validation/scoring,
persistence, UI state, worker cleanup, or release packaging.

Durable session, candidate, bounds, owned crop, crop OCR, candidate-scoped
evidence, positive ownership, accepted bundle, rollout, and idempotency proof
apply to extraction-derived Coupon mutations. Accepted product-owned manual
create/edit, explicit user import, and migrations are exempt unless they
consume extraction-derived fields or the accepted packet explicitly governs
them. This scope exception must never weaken extracted-field, repository,
candidate, legacy, or full-image guards.

## 5. First-Loss Root-Cause Gate

No implementation may start until the agent completes the first-loss
root-cause gate. The orchestrator must block downstream patches when this gate
is incomplete, vague, or only describes symptoms.

The gate must record:

- first failing stage in the active flow,
- direct root cause at that stage,
- evidence proving that cause,
- rejected alternate causes and why the evidence rules them out,
- why the fix belongs at the proposed layer instead of a downstream patch.

For extraction, VLM, OCR, and merge bugs, the first failing stage must be named
against the extraction flow:

```text
full screenshot
-> layout ownership
-> crop active coupon/card/modal
-> crop OCR exact text
-> VLM field labels/states
-> merge
-> validation/scoring
-> save or review
```

Examples of blocked downstream patches include tuning merge thresholds before
proving OCR support exists, adding parser tolerance before proving the VLM
schema is the first loss, changing UI copy before proving save/review state is
wrong, or adding brand rules before proving generic routing and evidence failed.

## 6. Shortcut Blocker Gate

Before editing, the agent must complete
`docs/agents/templates/shortcut-audit.md`. The orchestrator should reject plans
that:

- add brand-specific branches outside documented adapters or normalizers,
- send full multi-card screenshots into final field extraction when a crop is
  available,
- let VLM/model output become final coupon text without OCR or visible evidence,
- save before validator/scorer trust is known,
- hide business behavior inside ViewModels or workers when a use case, policy,
  parser, or validator is the right owner,
- tune timeouts, thresholds, regex piles, or phrase lists as a substitute for
  routing, fixtures, or validation.

## 7. Implementation Gate

Implementation must be narrow and owned by the selected agent. The agent must
state why each edited file is in scope.

If new behavior is needed, prefer this order:

1. routing or ownership fix,
2. parser/schema fix,
3. merge or validation policy fix,
4. use case or domain boundary fix,
5. UI state rendering fix,
6. documented adapter/config rule.

Hardcoded patches are allowed only when they are explicitly product-owned,
isolated behind an adapter/config, and covered by regression evidence.

Before behavior-dependent implementation, compare root instructions, the
accepted Planner packet, role contract, this workflow, product/architecture
docs, tests, and runtime evidence. Any unresolved conflict that materially
affects behavior, scope, evidence, commit, rollout, or release blocks the
implementation. This blocker applies across every layer, not only UI.

## 8. QA Gate

QA must connect validation to the product acceptance criteria, not only to build
success. Before handoff, record:

```text
Acceptance criteria covered:
Regression tests added or reused:
Manual/device evidence:
Negative cases checked:
Known untested risk:
```

For Android behavior visible on a phone, device proof is required when the user
asks about phone behavior, screenshots, logcat, installed app behavior, release
artifacts, or store upload readiness. If the device is unavailable, mark the
release decision as blocked or partially verified.

## 9. Validation Gate

Run the smallest meaningful checks first, then the required project checks when
Android code changed:

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

For documentation-only framework changes, run:

```bash
python3 scripts/check_agent_framework.py
git diff --check
```

If a required check is not run, the handoff must say why and what risk remains.

Immediately before its first edit, Developer must preserve the branch, HEAD,
`git status --short`, full `git diff`, and full `git diff --cached`. Immediately
before staging it must compare all five against that snapshot and identify
task-owned changes, unrelated preserved changes, and unexpected drift.
Developer checks before commit validate the accepted implementation worktree;
they do not prove the exact committed tree.

When dirt in the primary worktree can affect required tests, Tester must use an
orchestrator-provided clean worktree at the exact task commit. Neither Tester
nor the orchestrator may clean, reset, or stash the primary worktree to obtain
that proof. If a required clean worktree cannot be provided, Tester returns
`PARTIAL` or `BLOCKED` and identifies the missing exact-commit evidence.

## 9A. Commit Gate

For a code-changing task, the Planner packet must include:

```text
Commit subject:
Commit problem statement:
Commit scope manifest:
Commit readiness: READY | BLOCKED
KB update required: YES | NO — reason and target
Postmortem required: YES | NO — reason and target
```

The commit subject must be imperative, specific, no more than 72 characters,
and describe the solution to the proven problem. Developer must use it verbatim.
The commit body must copy the Planner problem statement verbatim after
`Problem:` and include evidence-backed `First loss:`, `Solution:`, and `Tests:`
lines.

Developer is the only commit author in this chain. It may commit only after its
required implementation checks pass. It must stage explicit task-owned paths or
separable hunks and verify the staged file list and staged diff. `git add .`,
`git add -A`, wildcard staging, unrelated dirty-worktree changes, and
`--no-verify` are forbidden. If task changes cannot be separated from existing
user changes, the commit is blocked.

Tester must verify the commit hash, exact subject and problem statement,
committed file list, and that the tested tree equals the committed tree before
returning `READY`. Developer's pre-commit checks are supporting evidence only;
Tester must independently prove the exact commit, using the clean-worktree rule
above when primary dirt could contaminate the result. A local commit is not
permission to amend, rebase, squash,
push, or force-push; those actions require an explicit user request.

## 10. Release Decision Gate

Every handoff must make an explicit release decision:

```text
Release decision: ready | blocked | partial | docs-only
Why:
Artifact or evidence:
Install/device/store verification:
Rollback/containment:
Follow-up owner:
```

Use `ready` only when acceptance criteria and required checks are satisfied.
Use `partial` when code/docs are improved but device, store, or data migration
proof is still missing. Use `blocked` when a required external condition, such
as an unauthorized device, prevents honest completion.

## 11. Knowledge-Base Gate

After every non-trivial code change, Developer must follow the Knowledge Base
update protocol from `docs/knowledge-base/knowledge-base-contract.md` and fill
`docs/agents/templates/kb-update-decision.md`.

Planner must output `KB update required: YES | NO` with a reason and target.
Developer must complete the KB decision template in either case. Tester must
verify the Planner decision, Developer record, target, and resulting content.

The agent must update `docs/knowledge-base/static-memory.md`,
`docs/knowledge-base/dynamic-memory.md`, or a detailed topic doc when the change
creates a durable lesson. If no KB update is needed, the handoff must say why.

Documentation-only framework changes that alter agent behavior should also be
recorded in dynamic memory because they affect future execution.

## 12. Postmortem Gate

When the task fixes a real bug, logcat issue, failed extraction, review comment,
release blocker, or data corruption risk, the handoff must include a short
postmortem:

```text
Incident/failure:
First loss:
Root cause:
Why previous process missed it:
Prevention added:
Remaining prevention gap:
```

Planner must output `Postmortem required: YES | NO` with a reason and target.
When YES, Developer must complete every field shown above and Tester must
verify each field against the accepted evidence.

The postmortem can live in the final handoff for small fixes. If it creates a
durable lesson, mirror it into dynamic memory or the relevant detailed
knowledge-base page.

## 13. Handoff Gate

The final handoff must include:

```text
Changed files:
Agent used:
Product acceptance criteria:
Current behavior:
Engineering owner/layer:
First-loss/root-cause gate:
Shortcut audit result:
QA evidence:
Knowledge-base decision:
KB update required and reason/target:
Postmortem required and reason/target:
Evidence before change:
Evidence after change:
Validation commands and results:
Release decision:
Postmortem/prevention:
Remaining risk:
Next recommended agent:
```

The orchestrator should reject handoffs that use words like "should work" when
tests, code references, logs, or documented evidence were available.

## Definition Of Done

A task is done only when:

- product acceptance criteria are met or honestly marked blocked/partial,
- engineering scope and architecture layer ownership are respected,
- QA evidence covers the acceptance criteria and known failure mode,
- validation commands pass or blocked checks are explicitly explained,
- release decision is ready, partial, blocked, or docs-only,
- evidence packet links claims to tests, logs, screenshots, database rows, code
  paths, or artifacts,
- knowledge base is updated or the no-update reason is recorded,
- postmortem/prevention is recorded for real bugs and release blockers,
- one owner remains accountable for any follow-up risk.

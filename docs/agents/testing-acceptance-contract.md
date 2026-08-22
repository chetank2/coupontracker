# Testing And Acceptance Contract

This document is the canonical evidence and acceptance contract for
CouponTracker delivery. Role files and workflow docs must reference it instead
of copying test, negative-case, device, and status inventories.

## Evidence Identity And Independence

Developer checks validate the accepted implementation worktree; they do not
prove the exact committed tree. Tester must freeze the branch, exact task
commit, dirty diff, test/build variant, fixture identity, and relevant runtime
identity. When primary-worktree dirt can affect a required check, Tester uses
an orchestrator-provided clean worktree at the exact task commit. Tester never
cleans, resets, or stashes the primary worktree. If required clean proof is
unavailable, the result is `PARTIAL` or `BLOCKED` with the missing proof named.

Tester verifies the exact commit hash, canonical subject and `Problem:` text,
accurate `First loss:`, `Solution:`, and `Tests:` lines, committed file set,
and that the tested tree equals the committed tree. A mixed-scope or misleading
commit is `BLOCKED` and returns to Developer.

## Validation Order

Run the smallest scenario-specific check first, then applicable invariant
scripts and repository checks. For Android changes use Java 17 and run:

```bash
git diff --check
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

Candidate work also runs `scripts/check_candidate_pipeline_invariants.py`.
Agent-framework-only work runs `python3 scripts/check_agent_framework.py` and
`git diff --check`; Gradle and device proof are unnecessary unless the accepted
packet adds Android behavior or explicitly requires them. Record every command,
exit result, skipped check, and resulting risk. A build pass is not behavior
proof.

## Extraction Negative Matrix

When extraction behavior is in scope, prove the applicable failures stay safe:

- cross-card store, code, expiry, or description pollution;
- reordered, added, partial, duplicate, or full-source regions;
- missing, unknown, duplicate, or stale proposal IDs;
- forbidden model-produced bounds or exact fields;
- missing, disabled, malformed, timed-out, or cancelled model work;
- missing crop, ambiguous ownership, mixed crop, unknown state, or invalid
  evidence bundle;
- duplicate WorkManager delivery, process restart, stale recovery action,
  duplicate commit, and idempotent replay;
- direct repository writers, merge updates, legacy paths, and stale-value
  preservation; and
- `SHADOW`, partial, rejected, and model-failure paths producing zero Coupon
  writes.

Map every committed exact field to crop OCR/visible evidence and positive crop
ownership. Inspect initial and post-worker persisted rows when persistence is
in scope; later rejection does not prove initial-save safety. Apply the scope
and authority rules in `extraction-architecture-contract.md` without weakening
accepted manual/import/migration exemptions or extraction guards.

## Scenario And Device Proof

Acceptance evidence must connect each product criterion to the relevant source
or fixture, logs, session/candidate/evidence rows, initial and post-worker
Coupon rows, UI state or screenshot, and artifact/package identity. Phone, UI,
logcat, installation, model-runtime, corpus, release-artifact, or store claims
require a current device when the accepted packet says they are in scope.

For device proof record serial, model/API, model identity/configuration,
configured and effective pipeline mode, resolved APK path and SHA-256, package
name, version name/code, and installed `lastUpdateTime`. Never assume a fixed
APK path or infer runtime behavior from source/build success. If required
device proof is unavailable, return `PARTIAL` or `BLOCKED`.

## Framework And Governance Proof

Verify the accepted Product Intake criteria, Planner scope, MCP status and any
fallback, material-conflict disposition, KB decision, postmortem decision and
all required fields, safety/auto-save gates, intentionally untouched files,
known risk, rollback, and follow-up owner. Required graph proof that cannot be
obtained causes an honest downgrade or block; graph output never substitutes
for source or runtime evidence.

## GitHub Delivery Proof

Apply `github-delivery-contract.md` when a task can progress beyond a local
commit. Tester runs one named phase at a time and freezes the identity relevant
to that phase:

- **Pre-publication:** persisted product spec revision, risk, local
  branch/base, exact commit, clean-worktree evidence when required, rollback,
  and proof that no remote mutation was performed without authorization.
- **PR/CI/review:** repository, PR URL/number, remote head SHA, base, body and
  scope, required check names/conclusions, required reviews/code owners,
  unresolved conversations or change requests, and mergeability.
- **Post-merge:** authorized merge method, resulting target commit/tree,
  accepted change presence, required target-branch CI/deployment proof, PR
  merged state, rollback reference, and branch preservation unless cleanup was
  separately authorized.

Pre-publication `READY` is not publication authorization. PR/CI/review `READY`
is not merge authorization. A changed head, base, spec revision, or merge method
invalidates the affected proof. Missing permission, remote-policy evidence, CI,
or review evidence produces `PARTIAL` or `BLOCKED` according to the accepted
phase; it is never filled by inference. Tester does not fetch as a side effect,
push, create/update PRs, merge, dismiss reviews, change protection, or delete
branches.

## Status Contract

Tester emits exactly one final status per named verification phase:

- `Status: READY` only when the exact commit, accepted criteria, and every
  required proof pass independently;
- `Status: PARTIAL` when useful proof passes but a required non-critical
  environment, device, artifact, or clean-worktree proof is unavailable; or
- `Status: BLOCKED` for failing criteria, unsafe/mixed scope, missing critical
  proof, material unresolved conflict, or commit-integrity failure.

Stable-scope defects return to Developer. Changed root cause, scope, owning
layer, or rollout risk returns to Planner. Tester verifies and never fixes,
stages, commits, amends, or pushes.

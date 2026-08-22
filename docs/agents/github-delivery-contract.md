# Permission-Aware GitHub Delivery Contract

This document is the canonical contract for taking a CouponTracker task from an
accepted local implementation through branch publication, pull-request review,
merge, and post-merge verification. It extends, and does not replace, the
Planner -> orchestrator acceptance -> Developer -> Tester chain. A local commit
is the default terminal artifact unless every later mutation is separately
authorized and proven.

## Authority Boundaries

Repository access, cached credentials, an authenticated CLI, or a prior request
to implement code is not permission to publish or merge. The orchestrator must
record the authority source, exact target, and expiry or one-shot scope for each
external mutation.

Credentials are not permission.

The lifecycle has separate permissions:

1. **Local implementation authorization** permits the accepted branch/worktree,
   scoped edits, checks, staging, and local task commit.
2. **Publication authorization** permits only the named repository, remote,
   branch, exact local commit, and pull-request create/update action. It is valid
   only after pre-publication Tester `READY`. It does not permit merge.
3. **Merge authorization** is a later, explicit decision for the named pull
   request, exact reviewed head SHA, base branch, and merge method. It is valid
   only after PR/CI/review Tester `READY`. Publication authorization does not
   imply it.
4. **Cleanup authorization** is separate again. Branch deletion is disabled by
   default even after merge.

The user, or a product/repository authority explicitly delegated in the
persisted product spec, grants publication and merge authorization. The
orchestrator records and validates authority but cannot infer or self-grant it.
Developer is the only project agent that may execute an authorized push or PR
mutation. Merge is executed by the explicitly named authorized actor; if that
actor is Developer, the authorization must say so. Tester is always read-only
with respect to Git and GitHub state.

Force-push, history rewrite, amend, rebase, squash of local history, bypassing
hooks or required checks, changing branch protection, dismissing reviews, and
branch deletion are prohibited by default. Each requires a separately accepted
task and explicit authorization; force-push and history rewrite are never
implied by ordinary publication or merge approval.

## Risk-Based Persisted Product Spec

Planner assigns `LOW`, `MEDIUM`, `HIGH`, or `CRITICAL` risk and explains the
classification. The accepted product intent must be persisted before delivery
continues when any of these conditions holds:

- risk is `MEDIUM`, `HIGH`, or `CRITICAL`;
- publication, a pull request, merge, release, migration, data/security impact,
  extraction trust, or destructive behavior is in scope; or
- acceptance, rollback, required CI, review ownership, or authority would
  otherwise depend only on chat context.

Use `docs/agents/templates/product-spec.md` and store a repository document,
normally under `docs/superpowers/specs/`, or cite an existing accepted durable
spec. A `LOW`-risk local-only task may retain the complete product intake in the
accepted Planner packet, but the orchestrator must persist it before requesting
publication. A spec revision that materially changes behavior, scope, risk,
authority, base branch, or release evidence returns to Planner and requires new
orchestrator acceptance.

The persisted spec records at least: provenance, owner, risk and rationale,
user-visible outcome, acceptance criteria, non-goals, repository/remote,
working branch, base branch, PR intent, required CI, review policy, publication
authority, merge authority, merge method, post-merge proof, rollback, and
cleanup policy.

## Planner Delivery Packet

For any task that may progress beyond a local commit, Planner must add this
GitHub delivery plan to the normal packet:

```text
Persisted product spec path and revision:
Risk class and rationale:
Repository and remote:
Starting branch and exact base SHA:
Working branch and creation/reuse rule:
Target base branch:
Commit plan and exact scope:
Publication requested: YES | NO
Publication authorization state/source/scope:
PR title/body/draft state/labels/linked issue:
Required CI checks and source of truth:
Required reviewers/owners and review policy:
Merge eligibility and merge method:
Merge authorization state/source/scope:
Post-merge verification plan:
Rollback/revert/containment plan:
Branch cleanup policy: PRESERVE unless separately authorized
```

Unknown branch protection, CI, review, or merge requirements must be named as
missing evidence. Planner may make a local-only packet ready while marking
publication blocked; it must not invent remote policy or authority.

## Developer Phases

### Local implementation

Developer verifies the accepted starting branch/base identity, creates or uses
only the accepted local working branch, implements the exact scope, runs the
required checks, and creates the local task commit. Existing dirty-worktree and
exact-message rules remain mandatory. A local commit is not evidence of remote
publication.

### Publication

Developer may push or create/update a pull request only when all of the
following are recorded together:

- pre-publication Tester status is `READY` for the exact local commit;
- explicit publication authorization names repository, remote, branch, exact
  commit, and allowed push/PR actions;
- the destination branch and remote do not conflict with the accepted plan;
- no history rewrite, force-push, or unrelated commits/files are required; and
- the PR content follows `docs/agents/templates/github-pr.md`.

Before mutation, Developer performs read-only identity checks and repeats the
exact intended command/target in the handoff. After mutation, it records the
remote branch SHA, PR URL/number, head/base, and resulting PR body. A rejected
non-fast-forward push, unexpected remote drift, target mismatch, or permission
error stops publication and returns to the orchestrator; Developer does not
repair it with force or history rewrite.

Developer must not fetch, push, create/update a PR, merge, or delete a branch
when the accepted task is local-only.

### Merge and cleanup

No project agent treats green CI, approval, or publication authorization as
merge permission. After PR/CI/review Tester `READY`, the orchestrator presents
the exact PR, head SHA, base, checks, approvals, known risk, and merge method to
the authorized decision-maker. Merge occurs only after explicit merge
authorization matching that identity. Drift invalidates the authorization and
returns the PR to Tester.

Branch deletion is not part of merge. Preserve local and remote branches unless
a separate cleanup authorization names the exact branch and repository.

## Tester Verification Phases

Each Tester run emits exactly one phase-scoped `Status: READY`, `Status:
PARTIAL`, or `Status: BLOCKED` and names the phase and return owner.

### Phase 1: Pre-publication

Independently verify the exact local commit, canonical message, accepted file
set, clean-worktree test identity when required, product spec revision, branch
and base plan, rollback, and that no unauthorized remote action occurred. Only
`READY` unlocks consideration of publication authorization.

### Phase 2: PR/CI/review

After authorized publication, independently verify the PR URL/number,
repository, remote branch, exact head SHA, target base, PR body, linked spec and
evidence, required CI/check conclusions, required reviews/code-owner policy,
unresolved conversations or change requests, mergeability, and absence of
unauthorized commits or scope. Only `READY` allows the orchestrator to request
merge authorization. A new head SHA invalidates earlier phase evidence.

### Phase 3: Post-merge

After authorized merge, verify the actual merge method and resulting target
branch commit/tree, accepted change presence, target-branch CI or deployment
proof required by the spec, PR merged state, rollback reference, and preserved
branches unless cleanup was separately authorized. This phase reports delivery
outcome; it cannot retroactively authorize the merge.

## Orchestrator Accountability And Stop Rules

The orchestrator owns the lifecycle ledger: accepted spec revision, Planner
packet, branch/base identity, Developer commit, each Tester phase, authority
records, remote results, merge decision, post-merge proof, and remaining risk.
Delegation does not transfer this accountability.

Stop and return to Planner when product intent, scope, risk, owning layer, base
branch, merge method, or rollout plan materially changes. Return to Developer
for stable-scope implementation or PR defects. Return to the authorization
owner when permission is absent, ambiguous, expired, or mismatched. Never use a
remote mutation to discover whether permission existed.

## Local-Only Evidence

Framework work may intentionally stop after a local commit and pre-publication
verification. In that case record `Publication requested: NO`, perform no
remote mutations, skip PR/CI/review and post-merge phases as out of scope, and
state that no claim about current GitHub state was made.

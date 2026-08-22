# GitHub Pull Request Template

Use this body only after pre-publication Tester `READY` and explicit publication
authorization for the exact repository, branch, and commit.

```text
## Product intent

Persisted product spec:
Spec revision/identity:
User problem:
User-visible outcome:
Risk class and rationale:

## Change

Exact head commit:
Target base branch:
Scope implemented:
Non-goals preserved:
First loss and root cause:
Solution and owning layer:

## Evidence

Acceptance criteria covered:
Developer checks:
Pre-publication Tester status/evidence:
Required CI checks:
Known untested risk:

## Review and delivery

Required reviewers/code owners:
Review focus:
Rollback/revert/containment:
Merge method planned:
Merge authorization: NOT GRANTED — publication does not authorize merge
Post-merge verification owner/plan:
Branch cleanup: PRESERVE unless separately authorized
```

Rules:

- The PR head SHA, base branch, spec, and evidence must match the accepted
  delivery packet.
- Do not claim CI, review, merge, deployment, device, or release proof that has
  not run.
- Updating the PR after a new commit requires fresh pre-publication Tester proof
  and publication authorization for that exact commit.
- Keep merge authorization separate from PR publication and preserve branches
  by default.

# QA Plan Template

Use this before handoff for code, extraction, worker, UI, release, or device
behavior changes.

```text
Task:
QA owner:
Acceptance criteria covered:
Unit tests:
Integration or worker tests:
Screenshot/fixture tests:
Device checks:
Regression cases:
Negative cases:
Stale-phone/install verification:
Database/logcat/artifact checks:
MCP status and fallback:
Exact task commit:
Delivery phase:
Persisted product spec path/revision and risk:
Local branch and exact base SHA:
Publication authorization verified for exact target: YES / NO / NOT APPLICABLE
PR URL/number and exact head/base:
Required CI checks and conclusions:
Required reviews/code owners and unresolved requests:
Merge authorization verified separately: YES / NO / NOT APPLICABLE
Post-merge commit/tree and target-branch proof:
Branch preservation/cleanup authorization:
Primary-worktree dirt can affect tests: YES / NO
Clean worktree provider/path when required:
Primary worktree preserved without clean/reset/stash:
Untested risk:
Blocked checks and why:
KB decision verified:
Postmortem decision and required fields verified:
Material conflicts and disposition:
Pass/fail decision:
Signoff owner:
```

Rules:

- Tie every check to a product acceptance criterion or a known failure mode.
- Device-visible behavior needs device proof unless the handoff marks the
  release decision as partial or blocked.
- Do not hide untested risk behind a passing Gradle build.
- Developer pre-commit results are supporting evidence, not proof of the exact
  commit. If required clean-worktree proof is unavailable, choose `PARTIAL` or
  `BLOCKED` rather than testing through contaminating primary dirt.
- Pre-publication READY does not authorize publication, and PR/CI/review READY
  does not authorize merge. Name the phase and frozen identity for each status.

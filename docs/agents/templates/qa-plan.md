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
Untested risk:
Blocked checks and why:
Pass/fail decision:
Signoff owner:
```

Rules:

- Tie every check to a product acceptance criterion or a known failure mode.
- Device-visible behavior needs device proof unless the handoff marks the
  release decision as partial or blocked.
- Do not hide untested risk behind a passing Gradle build.

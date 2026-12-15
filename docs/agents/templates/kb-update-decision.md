# Knowledge-Base Update Decision Template

Use this after every non-trivial code change, discovery, repeated failure,
architecture decision, or completed refactor slice.

```text
KB decision:
Planner requirement: YES / NO
Planner reason:
Planner target:
  Update static memory / update dynamic memory / update detailed topic /
  update failure playbook / no KB update needed.

Files changed:
Why:
What it solves:
How it works:
Quality:
  Durable / Good / Temporary / Risky
Remaining risk:
Tests/evidence:
Follow-up:
If no KB update:
  Why there is no durable lesson:
Postmortem required: YES / NO
Postmortem reason:
Postmortem target:
If required:
  Incident/failure:
  First loss:
  Root cause:
  Why previous process missed it:
  Prevention added:
  Remaining prevention gap:
```

Routing:

- Stable product or architecture rule -> `docs/knowledge-base/static-memory.md`
  or detailed topic doc.
- Dated fix, branch behavior, device lesson, or open follow-up ->
  `docs/knowledge-base/dynamic-memory.md`.
- Source ownership changed -> detailed topic/source map.
- Real failure fixed -> dynamic memory plus failure playbook or regression note.
- Pure mechanical change with no durable lesson -> final handoff states why.

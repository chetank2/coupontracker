# Static Architecture Scanner Rules

Use `codebase-memory-mcp` as a static code graph scanner for CouponTracker. It
is a repo-side analysis aid, not an Android runtime agent and not a replacement
for device evidence.

## Purpose

Use the scanner to answer structural questions:

- Which functions call this code?
- What does this function call?
- Which classes or methods are hotspots by size, fan-in, fan-out, complexity,
  or cognitive load?
- Which symbols are affected by a proposed refactor?
- Where are extraction, worker, data, UI, and model boundaries crossing?

Do not use the scanner to decide runtime truth. For coupon failures, logcat,
screenshots, OCR text, model output, database rows, and UI state remain the
evidence of record.

## Availability And Failure Contract

Every Planner, Developer, and Tester report must record `MCP status: available
| unavailable | unconfigured | failed` with the relevant project/index state or
error. When MCP discovery is unavailable, stale, or insufficient, use targeted
source search and confirm the source directly. Never invent graph results. If
the accepted task explicitly requires graph evidence and it cannot be produced,
downgrade or block the affected conclusion instead of presenting targeted
source as graph proof.

## Installation Boundary

- Prefer the local binary at
  `/Users/C/Documents/codebase-memory-mcp-main/build/c/codebase-memory-mcp`
  when it exists.
- Keep indexes outside the repo by setting
  `CBM_CACHE_DIR=/private/tmp/cbm-cache`.
- Do not run `codebase-memory-mcp install` during CouponTracker work unless the
  user explicitly asks to change global MCP/Codex configuration.
- Do not add `.codebase-memory/` artifacts to the repository unless the user
  explicitly requests a shared graph artifact.
- Do not enable auto-index or hooks as part of normal CouponTracker debugging.

## Required Command Shape

Use absolute repo paths and a temp cache:

```bash
CBM_CACHE_DIR=/private/tmp/cbm-cache \
  /Users/C/Documents/codebase-memory-mcp-main/build/c/codebase-memory-mcp \
  cli index_repository '{"repo_path":"/Users/C/Documents/coupontracker-qwen"}'
```

Prefer focused app-path queries over broad whole-repo searches. This repo
contains Android app code, training scripts, docs, generated assets, C/C++
runtime files, and fixtures; broad searches can be noisy.

Good query scope:

```text
app/src/main/kotlin/com/example/coupontracker/
```

Useful sub-scopes:

```text
extraction/
worker/
domain/
data/repository/
ui/viewmodel/
util/CouponInputManager
```

## Architecture Audit Rules

Scanner findings are leads, not final conclusions. Before reporting a modularity
violation:

- Confirm the file and line in source.
- Identify the layers mixed by the function or class.
- Explain why that boundary matters for CouponTracker.
- Tie the issue back to the ideal extraction flow:
  `full screenshot -> layout ownership -> crop -> crop OCR -> VLM field states
  -> merge -> validation/scoring -> save or review`.
- Separate size/complexity from true responsibility mixing.
- Do not call a function bad only because it is long.

## Recommended Queries

Find large or cognitively complex app methods:

```bash
CBM_CACHE_DIR=/private/tmp/cbm-cache \
  /Users/C/Documents/codebase-memory-mcp-main/build/c/codebase-memory-mcp \
  cli query_graph '{"project":"Users-C-Documents-coupontracker-qwen","query":"MATCH (n:Method|Function) WHERE n.file_path CONTAINS \"app/src/main/kotlin/com/example/coupontracker\" AND (n.file_path CONTAINS \"extraction\" OR n.file_path CONTAINS \"worker\" OR n.file_path CONTAINS \"domain\" OR n.file_path CONTAINS \"data/repository\" OR n.file_path CONTAINS \"util/CouponInputManager\") RETURN n.name, n.file_path, n.start_line, n.lines, n.complexity, n.cognitive ORDER BY n.lines DESC LIMIT 25"}'
```

Trace a function:

```bash
CBM_CACHE_DIR=/private/tmp/cbm-cache \
  /Users/C/Documents/codebase-memory-mcp-main/build/c/codebase-memory-mcp \
  cli trace_path '{"project":"Users-C-Documents-coupontracker-qwen","function_name":"doWork","direction":"both","max_depth":2}'
```

List indexed projects:

```bash
CBM_CACHE_DIR=/private/tmp/cbm-cache \
  /Users/C/Documents/codebase-memory-mcp-main/build/c/codebase-memory-mcp \
  cli list_projects
```

## Reporting Contract

A scanner-backed audit must report:

- Scanner command or query used.
- Project/index status when relevant.
- Candidate function or class.
- File and start line.
- Metrics used, such as lines, fan-in, fan-out, complexity, or cognitive score.
- Confirmed mixed responsibilities.
- Root architectural fix, not a local patch.
- Remaining uncertainty where graph output is noisy.
- MCP status and any fallback used.

## Hard Limits

- Do not let graph output override source-code reading.
- Do not use scanner output as proof that a phone upload succeeded or failed.
- Do not use scanner output as proof that Gemma, OCR, WorkManager, Room, or UI
  behaved a certain way at runtime.
- Do not treat docs, generated assets, fixtures, or training scripts as app
  architecture unless the task explicitly includes them.
- Do not install hooks or global agent config while debugging an Android issue.

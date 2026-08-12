#!/usr/bin/env python3
"""Validate repo-side development agent framework documents."""

from __future__ import annotations

import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent

REQUIRED_SNIPPETS = {
    Path("AGENTS.md"): [
        "planner -> orchestrator acceptance -> developer -> tester",
        "canonical commit subject",
        "Tester must verify the commit hash",
        "must not",
    ],
    Path(".codex/config.toml"): [
        "[agents]",
        "max_concurrent_threads_per_session = 3",
    ],
    Path(".codex/agents/planner.toml"): [
        'name = "planner"',
        'sandbox_mode = "read-only"',
        "first failing stage",
        "rejected alternate causes",
        "PLAN READY or BLOCKED",
        "Commit subject:",
        "Commit problem statement:",
        "Commit scope manifest:",
    ],
    Path(".codex/agents/developer.toml"): [
        'name = "developer"',
        'sandbox_mode = "workspace-write"',
        "cannot approve your own release",
        "existing independent",
        "scripts/check_candidate_pipeline_invariants.py",
        "git diff --cached --name-only",
        "Problem: ",
        "Do not amend, rebase, squash",
    ],
    Path(".codex/agents/tester.toml"): [
        'name = "tester"',
        'sandbox_mode = "workspace-write"',
        "do not fix",
        "do not apply patches",
        "Status: READY",
        "Status: PARTIAL",
        "Status: BLOCKED",
        "Verify commit integrity before READY",
        "match the Planner subject",
    ],
    Path("docs/agentic-build-agents.md"): [
        "docs/agents/orchestration-workflow.md",
        "product intake",
        "engineering ownership",
        "Pre-change gates",
        "first-loss/root-cause gate",
        "Proof report",
        "release decision",
        "docs/agents/static-architecture-scanner.md",
    ],
    Path("docs/agents/README.md"): [
        "not Android runtime agents",
        ".codex/agents/planner.toml",
        "Planner -> orchestrator acceptance -> Developer -> Tester",
        "There is no separate Knowledge Agent",
        "canonical commit subject",
        "Broad staging",
        "scripts/check_agent_framework.py",
        "senior architectural software engineers",
        "Product Company Operating Model",
        "Ownership Matrix",
        "Operating Cadence",
        "static-architecture-scanner.md",
    ],
    Path("docs/agents/static-architecture-scanner.md"): [
        "codebase-memory-mcp",
        "CBM_CACHE_DIR=/private/tmp/cbm-cache",
        "Do not run `codebase-memory-mcp install`",
        "Scanner findings are leads, not final conclusions",
        "Confirm the file and line in source",
        "Do not let graph output override source-code reading",
    ],
    Path("docs/agents/orchestration-workflow.md"): [
        "Default Agent Chain",
        "planner -> orchestrator acceptance -> developer -> tester",
        "Developer is the only production-code writer",
        "Commit Gate",
        "git add -A",
        "tested tree equals the committed tree",
        "Product Intake Gate",
        "Engineering Ownership Gate",
        "Pre-Change Evidence Gate",
        "First-Loss Root-Cause Gate",
        "first failing stage",
        "direct root cause",
        "rejected alternate causes",
        "block downstream patches",
        "Shortcut Blocker Gate",
        "Knowledge-Base Gate",
        "QA Gate",
        "Release Decision Gate",
        "Postmortem Gate",
        "Definition Of Done",
        "full screenshot",
        "crop active coupon/card/modal",
        "Product acceptance criteria",
        "Validation commands and results",
    ],
    Path("docs/agents/templates/evidence-packet.md"): [
        "Customer/user impact",
        "Release blocker status",
        "Ideal-flow comparison",
        "First-loss/root-cause gate",
        "First failing stage",
        "Direct root cause",
        "Evidence for root cause",
        "Rejected alternate causes",
        "Why fix belongs at this layer",
        "OCR exact-text evidence",
        "Owner signoff",
        "Unverified claims",
    ],
    Path("docs/agents/templates/product-spec.md"): [
        "User problem",
        "Acceptance criteria",
        "Rollout or release plan",
        "Not doing",
    ],
    Path("docs/agents/templates/qa-plan.md"): [
        "Acceptance criteria covered",
        "Device checks",
        "Untested risk",
        "Pass/fail decision",
    ],
    Path("docs/agents/templates/decision-record.md"): [
        "Alternatives considered",
        "Tradeoffs",
        "Consequences",
        "Evidence packet",
    ],
    Path("docs/agents/templates/shortcut-audit.md"): [
        "Crop-first",
        "Hardcoding",
        "Block the change",
    ],
    Path("docs/agents/templates/kb-update-decision.md"): [
        "Quality:",
        "Tests/evidence:",
        "If no KB update:",
    ],
}


def main() -> int:
    failures: list[str] = []

    for relative_path, snippets in REQUIRED_SNIPPETS.items():
        path = REPO_ROOT / relative_path
        if not path.exists():
            failures.append(f"Missing required file: {relative_path}")
            continue

        text = path.read_text(encoding="utf-8")
        for snippet in snippets:
            if snippet not in text:
                failures.append(f"{relative_path} is missing required text: {snippet}")

    if failures:
        for failure in failures:
            print(failure, file=sys.stderr)
        return 1

    print("Agent framework check passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

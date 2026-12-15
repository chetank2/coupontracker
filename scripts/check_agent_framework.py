#!/usr/bin/env python3
"""Validate repo-side development agent framework documents."""

from __future__ import annotations

import json
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent

SPECIALIST_EXPECTATIONS = {
    "repo_navigator": ("gpt-5.6-terra", "medium"),
    "architecture_engineer": ("gpt-5.6-sol", "high"),
    "extraction_pipeline_engineer": ("gpt-5.6-sol", "high"),
    "ai_vlm_engineer": ("gpt-5.6-sol", "high"),
    "ocr_parsing_engineer": ("gpt-5.6-sol", "high"),
    "ui_state_engineer": ("gpt-5.6-terra", "medium"),
    "ui_visual_accessibility_engineer": ("gpt-5.6-terra", "medium"),
    "data_migration_engineer": ("gpt-5.6-sol", "high"),
    "worker_runtime_engineer": ("gpt-5.6-sol", "high"),
    "refactor_slice_engineer": ("gpt-5.6-sol", "high"),
    "dataset_annotation_engineer": ("gpt-5.6-terra", "medium"),
    "extraction_regression_engineer": ("gpt-5.6-sol", "high"),
    "evidence_observability_engineer": ("gpt-5.6-terra", "medium"),
    "performance_reliability_engineer": ("gpt-5.6-sol", "high"),
    "security_privacy_engineer": ("gpt-5.6-sol", "high"),
    "release_engineer": ("gpt-5.6-terra", "medium"),
    "code_health_auditor": ("gpt-5.6-sol", "high"),
    "device_qa_advisor": ("gpt-5.6-terra", "medium"),
}

SPECIALIST_PATHS = tuple(
    Path(f".codex/agents/{name}.toml") for name in SPECIALIST_EXPECTATIONS
)

SPECIALIST_SUBAGENT_POLICY = (
    "Subagent policy: DISABLED_BY_DEFAULT; ORCHESTRATOR_EXPLICIT_ONLY."
)

TOML_PATHS = (
    Path(".codex/config.toml"),
    Path(".codex/agents/planner.toml"),
    Path(".codex/agents/developer.toml"),
    Path(".codex/agents/tester.toml"),
    *SPECIALIST_PATHS,
)

SPECIALIST_TOKEN_POLICY = (
    "advisory and read-only",
    "never edit, stage, commit",
    "Developer is sole writer",
    "Tester is sole acceptance authority",
    "Prefer codebase-memory-mcp",
    "search_graph -> trace_path -> get_code_snippet",
    "search_code/source only for literals/config or insufficient graph proof",
    "MCP status: available | unavailable | unconfigured | failed",
    "Default graph-call budget: 4",
    "named unresolved proof gap",
    "Do not scan the whole repo or reread entire docs",
    "Reuse accepted packet evidence",
    "Stop discovery once",
    "entrypoint, path, owner, risk, and proof gap",
    "concise",
)

ROLE_EXPECTATIONS = {
    Path(".codex/agents/planner.toml"): ("planner", "read-only"),
    Path(".codex/agents/developer.toml"): ("developer", "workspace-write"),
    Path(".codex/agents/tester.toml"): ("tester", "workspace-write"),
}

REQUIRED_SNIPPETS = {
    Path("AGENTS.md"): [
        "planner -> orchestrator acceptance -> developer -> tester",
        "canonical commit subject",
        "Tester must verify the commit hash",
        "orchestrator-provided Product Intake provenance",
        "full unstaged diff",
        "extraction-derived",
        "unavailable, unconfigured, or failed",
        "Unresolved conflicts",
        "docs/agents/extraction-architecture-contract.md",
        "docs/agents/testing-acceptance-contract.md",
        "docs/agents/github-delivery-contract.md",
        "canonical contract owns the detail",
        "Publication never authorizes merge",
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
        "Product Intake came from the orchestrator",
        "bounded assumption",
        "MCP status: available | unavailable | unconfigured | failed",
        "KB update required: YES | NO",
        "Postmortem required: YES | NO",
        "docs/agents/extraction-architecture-contract.md",
        "docs/agents/testing-acceptance-contract.md",
        "Unresolved conflicts",
        "persisted product spec",
        "Publication authorization is not merge authorization",
        "post-merge Tester phases",
    ],
    Path(".codex/agents/developer.toml"): [
        'name = "developer"',
        'sandbox_mode = "workspace-write"',
        "cannot approve your own release",
        "git diff --cached --name-only",
        "Problem: ",
        "Do not amend, rebase, squash",
        "Immediately before the first edit",
        "full `git diff --cached`",
        "MCP status: available | unavailable | unconfigured | failed",
        "docs/agents/extraction-architecture-contract.md",
        "docs/agents/testing-acceptance-contract.md",
        "complete the KB decision record",
        "Unresolved conflicts",
        "github-delivery-contract.md",
        "pre-publication Tester `READY`",
        "Publication authorization never permits merge",
        "Branch deletion requires separate cleanup authorization",
    ],
    Path(".codex/agents/tester.toml"): [
        'name = "tester"',
        'sandbox_mode = "workspace-write"',
        "do not fix",
        "never patch",
        "Status: READY",
        "Status: PARTIAL",
        "Status: BLOCKED",
        "Verify commit integrity before READY",
        "match the Planner subject",
        "orchestrator-provided clean worktree",
        "Never clean, reset, or stash the primary worktree",
        "MCP status: available | unavailable | unconfigured | failed",
        "docs/agents/extraction-architecture-contract.md",
        "docs/agents/testing-acceptance-contract.md",
        "KB/postmortem decisions",
        "github-delivery-contract.md",
        "Pre-publication verifies",
        "PR/CI/review verifies",
        "Post-merge verifies",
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
        "orchestrator-provided clean worktree",
        "extraction-derived Coupon",
        "Postmortem required:",
        "Unresolved conflicts",
        "There is no separate Knowledge Agent",
        "Developer knowledge-base update",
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
        "Commit-Safe Evidence Rules",
        "eight workflow fields",
        "clean worktree at the exact task commit",
        "Canonical Contract Ownership",
        "extraction-architecture-contract.md",
        "testing-acceptance-contract.md",
        "Unresolved conflicts",
        "github-delivery-contract.md",
        "pre-publication Tester `READY`",
        "separate explicit merge authorization",
    ],
    Path("docs/agents/static-architecture-scanner.md"): [
        "codebase-memory-mcp",
        "CBM_CACHE_DIR=/private/tmp/cbm-cache",
        "Do not run `codebase-memory-mcp install`",
        "Scanner findings are leads, not final conclusions",
        "Confirm the file and line in source",
        "Do not let graph output override source-code reading",
        "MCP status: available",
        "Never invent graph results",
        "downgrade or block",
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
        "extraction-architecture-contract.md",
        "testing-acceptance-contract.md",
        "canonical extraction contract",
        "Product acceptance criteria",
        "Validation commands and results",
        "Product Intake to Planner with provenance",
        "bounded assumption",
        "MCP status: available | unavailable | unconfigured | failed",
        "Immediately before its first edit",
        "orchestrator-provided clean worktree",
        "KB update required: YES | NO",
        "Postmortem required: YES | NO",
        "Unresolved conflict",
        "GitHub Delivery Gate",
        "persist the Product Intake",
        "explicit publication authorization",
        "PR/CI/review Tester READY",
        "Publication requested: NO",
    ],
    Path("docs/agents/extraction-architecture-contract.md"): [
        "canonical architecture and safety contract",
        "scanner | gallery/upload | Smart Capture | share | PDF | batch | detected crop",
        "durable typed intake item",
        "global OCR and layout proposals",
        "persisted candidate with owned durable crop",
        "crop OCR exact text and crop-scoped VLM visual states",
        "versioned candidate evidence bundle",
        "guarded idempotent Coupon commit or typed safe failure/recovery",
        "FULL_IMAGE_SENTINEL",
        "Authoritative Mutation Proof",
        "zero Coupon writes",
        "product-owned manual create/edit",
        "writes zero Coupons",
        "Automatic single- or multi-candidate save gates remain closed",
        "Planner permission alone is insufficient",
    ],
    Path("docs/agents/testing-acceptance-contract.md"): [
        "canonical evidence and acceptance contract",
        "orchestrator-provided clean worktree at the exact task commit",
        "Tester never cleans, resets, or stashes the primary worktree",
        "testDebugUnitTest",
        "check_candidate_pipeline_invariants.py",
        "check_agent_framework.py",
        "Extraction Negative Matrix",
        "direct repository writers",
        "SHADOW",
        "resolved APK path and SHA-256",
        "Status: READY",
        "Status: PARTIAL",
        "Status: BLOCKED",
        "Stable-scope defects return to Developer",
        "GitHub Delivery Proof",
        "Pre-publication `READY` is not publication authorization",
        "PR/CI/review `READY` is not merge authorization",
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
        "Product Intake provenance and eight-field check",
        "Pre-edit full unstaged diff identity",
        "Exact task commit and clean-worktree proof",
        "MCP status and fallback",
        "KB update required YES/NO",
        "Instruction/doc/test/runtime conflicts",
        "Publication authorization source and exact scope",
        "Merge authorization source and exact PR/head/base/method",
        "Post-merge Tester status",
    ],
    Path("docs/agents/templates/product-spec.md"): [
        "User problem",
        "Acceptance criteria",
        "Rollout or release plan",
        "Non-goals:",
        "Product Intake provenance",
        "Bounded assumptions for non-material gaps",
        "all eight workflow intake fields",
        "Risk class:",
        "Release target:",
        "Persisted spec path and revision",
        "Publication authorization state/source/exact scope",
        "Merge authorization state/source/exact scope",
        "Branch cleanup: PRESERVE unless separately authorized",
    ],
    Path("docs/agents/templates/qa-plan.md"): [
        "Acceptance criteria covered",
        "Device checks",
        "Untested risk",
        "Pass/fail decision",
        "MCP status and fallback",
        "Clean worktree provider/path when required",
        "KB decision verified",
        "Material conflicts and disposition",
        "Delivery phase:",
        "Publication authorization verified for exact target",
        "Merge authorization verified separately",
        "Post-merge commit/tree",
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
        "Planner requirement: YES / NO",
        "Postmortem required: YES / NO",
        "Why previous process missed it:",
    ],
    Path("docs/agents/github-delivery-contract.md"): [
        "canonical contract",
        "Risk-Based Persisted Product Spec",
        "Publication authorization",
        "Merge authorization",
        "Cleanup authorization",
        "pre-publication Tester `READY`",
        "PR/CI/review Tester `READY`",
        "Phase 3: Post-merge",
        "Credentials are not permission",
        "Force-push",
        "Branch deletion is disabled by default",
        "Local-Only Evidence",
    ],
    Path("docs/agents/templates/github-pr.md"): [
        "Persisted product spec",
        "Exact head commit",
        "Pre-publication Tester status/evidence",
        "Merge authorization: NOT GRANTED",
        "Branch cleanup: PRESERVE unless separately authorized",
    ],
    Path("docs/superpowers/specs/2026-08-22-permission-aware-github-delivery.md"): [
        "Risk class: MEDIUM",
        "Publication authorization: NOT GRANTED",
        "Merge authorization: NOT GRANTED",
        "PR/CI/review Tester `READY`",
        "performs no remote action",
    ],
    Path("docs/superpowers/specs/2026-08-22-token-efficient-specialist-agents.md"): [
        "Product Intake provenance",
        "Risk class: MEDIUM",
        "Publication requested: NO",
        "Merge authorization: NOT REQUESTED",
        "KB update required: YES",
        "Postmortem required: NO",
        "1dd0576d381312d8970f7e4a14aec8d0ce8dc154",
        "revision 2",
        SPECIALIST_SUBAGENT_POLICY,
    ],
    Path("docs/knowledge-base/dynamic-memory.md"): [
        "Permission-Aware GitHub Delivery Contract",
        "Incident/failure:",
        "First loss:",
        "Root cause:",
        "Why previous process missed it:",
        "Prevention added:",
        "Remaining prevention gap:",
    ],
}

FORBIDDEN_SNIPPETS = {
    Path("docs/agentic-build-agents.md"): [
        "### 10. Knowledge Base Agent",
        "run the Knowledge Base Agent update protocol",
        "-> Knowledge Base Agent",
    ],
    Path("docs/agents/orchestration-workflow.md"): [
        "run the Knowledge Base Agent protocol",
    ],
    Path(".codex/agents/planner.toml"): [
        "source image -> typed intake -> durable session",
        "scanner, gallery/upload, Smart Capture, share, PDF, batch",
    ],
    Path(".codex/agents/developer.toml"): [
        "durable session ID, candidate ID, bounds",
        "An extraction-derived authoritative Coupon mutation requires",
    ],
    Path(".codex/agents/tester.toml"): [
        "Mandatory negative evidence includes",
        "cross-card store/code/expiry pollution",
    ],
}

SEMANTIC_CONTRACTS = {
    "product-intake provenance and bounded assumptions": (
        (Path(".codex/agents/planner.toml"), "Product Intake came from the orchestrator"),
        (Path("docs/agents/orchestration-workflow.md"), "all eight fields"),
        (Path("docs/agents/templates/product-spec.md"), "bounded assumption"),
    ),
    "pre-edit identity and exact-commit evidence separation": (
        (Path(".codex/agents/developer.toml"), "Immediately before the first edit"),
        (Path("docs/agents/orchestration-workflow.md"), "do not prove the exact committed tree"),
        (Path("docs/agents/templates/evidence-packet.md"), "Pre-edit full staged diff identity"),
    ),
    "clean Tester worktree without primary mutation": (
        (Path(".codex/agents/tester.toml"), "orchestrator-provided clean worktree"),
        (Path(".codex/agents/tester.toml"), "Never clean, reset, or stash the primary worktree"),
        (Path("docs/agents/templates/qa-plan.md"), "Clean worktree provider/path when required"),
    ),
    "extraction-derived mutation scope and explicit exemptions": (
        (Path("AGENTS.md"), "extraction-derived"),
        (Path(".codex/agents/developer.toml"), "extraction-architecture-contract.md"),
        (Path("docs/agents/extraction-architecture-contract.md"), "explicit user import"),
        (Path("docs/agents/extraction-architecture-contract.md"), "never weakens"),
    ),
    "honest MCP status and fallback": (
        (Path(".codex/agents/planner.toml"), "MCP status: available | unavailable | unconfigured | failed"),
        (Path(".codex/agents/developer.toml"), "Never fabricate graph output"),
        (Path(".codex/agents/tester.toml"), "required graph proof"),
        (Path("docs/agents/static-architecture-scanner.md"), "downgrade or block"),
    ),
    "explicit KB and postmortem ownership": (
        (Path(".codex/agents/planner.toml"), "Postmortem required: YES | NO"),
        (Path(".codex/agents/developer.toml"), "every explicit field"),
        (Path(".codex/agents/tester.toml"), "every required postmortem field"),
        (Path("docs/agentic-build-agents.md"), "There is no separate Knowledge Agent"),
        (Path("docs/agents/orchestration-workflow.md"), "Developer must follow the Knowledge Base"),
        (Path("docs/agents/templates/kb-update-decision.md"), "Postmortem target:"),
    ),
    "material conflict blocker across behavior-dependent work": (
        (Path(".codex/agents/planner.toml"), "root instructions, the accepted packet"),
        (Path(".codex/agents/developer.toml"), "behavior-dependent implementation"),
        (Path(".codex/agents/tester.toml"), "behavior-dependent acceptance"),
        (Path("docs/agents/orchestration-workflow.md"), "applies across every layer"),
    ),
    "canonical extraction contract ownership": (
        (Path("AGENTS.md"), "extraction-architecture-contract.md"),
        (Path(".codex/agents/planner.toml"), "extraction-architecture-contract.md"),
        (Path(".codex/agents/developer.toml"), "extraction-architecture-contract.md"),
        (Path(".codex/agents/tester.toml"), "extraction-architecture-contract.md"),
        (Path("docs/agents/orchestration-workflow.md"), "canonical extraction contract"),
        (Path("docs/agents/README.md"), "sole detailed owner"),
    ),
    "canonical testing contract ownership": (
        (Path("AGENTS.md"), "testing-acceptance-contract.md"),
        (Path(".codex/agents/planner.toml"), "testing-acceptance-contract.md"),
        (Path(".codex/agents/developer.toml"), "testing-acceptance-contract.md"),
        (Path(".codex/agents/tester.toml"), "testing-acceptance-contract.md"),
        (Path("docs/agents/orchestration-workflow.md"), "canonical testing contract"),
        (Path("docs/agents/README.md"), "sole detailed owner"),
    ),
    "risk-based persisted product intent": (
        (Path(".codex/agents/planner.toml"), "Assign LOW, MEDIUM, HIGH, or CRITICAL risk"),
        (Path("docs/agents/orchestration-workflow.md"), "must persist the Product Intake"),
        (Path("docs/agents/templates/product-spec.md"), "Persisted spec path and revision"),
        (Path("docs/agents/github-delivery-contract.md"), "Risk-Based Persisted Product Spec"),
    ),
    "publication requires independent proof and explicit authority": (
        (Path("AGENTS.md"), "pre-publication Tester `READY`"),
        (Path(".codex/agents/developer.toml"), "explicit publication authorization naming repository"),
        (Path(".codex/agents/tester.toml"), "Pre-publication READY permits only the orchestrator"),
        (Path("docs/agents/github-delivery-contract.md"), "pre-publication Tester status is `READY`"),
    ),
    "merge authority is separate and post-merge is verified": (
        (Path("AGENTS.md"), "Publication never authorizes merge"),
        (Path(".codex/agents/planner.toml"), "Publication authorization is not merge authorization"),
        (Path(".codex/agents/developer.toml"), "Merge requires PR/CI/review Tester `READY`"),
        (Path(".codex/agents/tester.toml"), "Post-merge verifies"),
        (Path("docs/agents/testing-acceptance-contract.md"), "PR/CI/review `READY` is not merge authorization"),
        (Path("docs/agents/github-delivery-contract.md"), "Branch deletion is not part of merge"),
    ),
}


def _fallback_interpreters() -> list[str]:
    candidates = [
        "/opt/homebrew/bin/python3.13",
        "/opt/homebrew/bin/python3.12",
        "/opt/homebrew/bin/python3.11",
        "python3.13",
        "python3.12",
        "python3.11",
    ]
    resolved: list[str] = []
    for candidate in candidates:
        executable = candidate if Path(candidate).is_file() else shutil.which(candidate)
        if executable and executable not in resolved:
            resolved.append(executable)
    return resolved


def _parse_toml_with_subprocess(path: Path) -> tuple[dict[str, Any], str]:
    parser = (
        "import json,pathlib,sys,tomllib;"
        "print(json.dumps(tomllib.loads(pathlib.Path(sys.argv[1]).read_text(encoding='utf-8'))))"
    )
    errors: list[str] = []
    for executable in _fallback_interpreters():
        result = subprocess.run(
            [executable, "-c", parser, str(path)],
            check=False,
            capture_output=True,
            text=True,
        )
        if result.returncode == 0:
            return json.loads(result.stdout), f"stdlib tomllib subprocess {executable}"
        errors.append(f"{executable}: {result.stderr.strip() or 'parse failed'}")
    detail = "; ".join(errors) if errors else "no Python 3.11+ interpreter discovered"
    raise RuntimeError(
        "TOML parsing requires Python 3.11+ stdlib tomllib; "
        f"current interpreter has no tomllib and fallback failed: {detail}"
    )


def parse_toml(path: Path) -> tuple[dict[str, Any], str]:
    try:
        import tomllib
    except ModuleNotFoundError:
        return _parse_toml_with_subprocess(path)
    with path.open("rb") as handle:
        return tomllib.load(handle), f"stdlib tomllib {sys.version.split()[0]}"


def has_canonical_subagent_policy(instructions: str) -> bool:
    """Allow only the exact machine-readable marker to mention policy tokens."""
    lines = [line.strip() for line in instructions.splitlines() if line.strip()]
    policy_tokens = (
        "subagent",
        "spawn",
        "disabled_by_default",
        "orchestrator_explicit_only",
    )
    policy_lines = [
        line
        for line in lines
        if any(token in line.casefold() for token in policy_tokens)
    ]
    return (
        lines.count(SPECIALIST_SUBAGENT_POLICY) == 1
        and policy_lines == [SPECIALIST_SUBAGENT_POLICY]
    )


def validate_default_subagent_policy_self_test(failures: list[str]) -> None:
    accepted = f"Bounded discovery.\n{SPECIALIST_SUBAGENT_POLICY}\nConcise output."
    rejected = (
        "Always spawn subagents by default.",
        "Do not spawn subagents by default, but always spawn subagents by default.",
        "Do not fail to spawn subagents by default.",
        "Bounded discovery without a policy marker.",
        f"{SPECIALIST_SUBAGENT_POLICY}\n{SPECIALIST_SUBAGENT_POLICY}",
        f"{SPECIALIST_SUBAGENT_POLICY}\nSubagent policy: ENABLED_BY_DEFAULT.",
    )
    if not has_canonical_subagent_policy(accepted):
        failures.append("specialist subagent-policy self-test rejected canonical marker")
    if any(has_canonical_subagent_policy(value) for value in rejected):
        failures.append("specialist subagent-policy self-test accepted noncanonical policy")


def validate_toml_files(failures: list[str]) -> tuple[dict[Path, dict[str, Any]], set[str]]:
    parsed: dict[Path, dict[str, Any]] = {}
    parser_identities: set[str] = set()
    for relative_path in TOML_PATHS:
        path = REPO_ROOT / relative_path
        try:
            document, parser_identity = parse_toml(path)
        except (OSError, RuntimeError, ValueError) as error:
            failures.append(f"Could not parse {relative_path} as TOML: {error}")
            continue
        parsed[relative_path] = document
        parser_identities.add(parser_identity)

    config = parsed.get(Path(".codex/config.toml"), {})
    if config.get("agents", {}).get("max_concurrent_threads_per_session") != 3:
        failures.append(".codex/config.toml must parse to agents.max_concurrent_threads_per_session = 3")

    for relative_path, (expected_name, expected_sandbox) in ROLE_EXPECTATIONS.items():
        role = parsed.get(relative_path, {})
        if role.get("name") != expected_name:
            failures.append(f"{relative_path} parsed name must be {expected_name!r}")
        if role.get("sandbox_mode") != expected_sandbox:
            failures.append(f"{relative_path} parsed sandbox_mode must be {expected_sandbox!r}")
        if not isinstance(role.get("description"), str) or not role.get("description", "").strip():
            failures.append(f"{relative_path} must have a non-empty parsed description")
        if not isinstance(role.get("developer_instructions"), str) or not role.get("developer_instructions", "").strip():
            failures.append(f"{relative_path} must have non-empty parsed developer_instructions")

    for name, (model, effort) in SPECIALIST_EXPECTATIONS.items():
        relative_path = Path(f".codex/agents/{name}.toml")
        role = parsed.get(relative_path, {})
        description = role.get("description", "")
        instructions = role.get("developer_instructions", "")
        if role.get("name") != name:
            failures.append(f"{relative_path} parsed name must be {name!r}")
        if role.get("sandbox_mode") != "read-only":
            failures.append(f"{relative_path} specialist sandbox_mode must be 'read-only'")
        if model not in description or effort not in description:
            failures.append(
                f"{relative_path} description must recommend {model} at {effort} effort"
            )
        if not isinstance(instructions, str) or not instructions.strip():
            failures.append(f"{relative_path} must have non-empty parsed developer_instructions")
            continue
        for snippet in SPECIALIST_TOKEN_POLICY:
            if not contains_required_text(instructions, snippet):
                failures.append(f"{relative_path} missing specialist invariant: {snippet}")
        if not has_canonical_subagent_policy(instructions):
            failures.append(
                f"{relative_path} must contain exactly one canonical subagent-policy marker and no other policy-token line"
            )
    return parsed, parser_identities


def contract_text(relative_path: Path, parsed_toml: dict[Path, dict[str, Any]]) -> str:
    if relative_path in ROLE_EXPECTATIONS:
        return str(parsed_toml.get(relative_path, {}).get("developer_instructions", ""))
    return (REPO_ROOT / relative_path).read_text(encoding="utf-8")


def contains_required_text(document: str, required_text: str) -> bool:
    normalized_document = " ".join(document.casefold().split())
    normalized_required = " ".join(required_text.casefold().split())
    return normalized_required in normalized_document


def validate_semantic_contracts(
    failures: list[str], parsed_toml: dict[Path, dict[str, Any]]
) -> None:
    for contract, requirements in SEMANTIC_CONTRACTS.items():
        for relative_path, required_text in requirements:
            if not contains_required_text(
                contract_text(relative_path, parsed_toml), required_text
            ):
                failures.append(
                    f"Semantic contract {contract!r} missing from {relative_path}: {required_text}"
                )


def main() -> int:
    failures: list[str] = []
    validate_default_subagent_policy_self_test(failures)
    parsed_toml, parser_identities = validate_toml_files(failures)

    for relative_path, snippets in REQUIRED_SNIPPETS.items():
        path = REPO_ROOT / relative_path
        if not path.exists():
            failures.append(f"Missing required file: {relative_path}")
            continue

        text = path.read_text(encoding="utf-8")
        for snippet in snippets:
            if not contains_required_text(text, snippet):
                failures.append(f"{relative_path} is missing required text: {snippet}")

    for relative_path, snippets in FORBIDDEN_SNIPPETS.items():
        text = (REPO_ROOT / relative_path).read_text(encoding="utf-8")
        for snippet in snippets:
            if contains_required_text(text, snippet):
                failures.append(f"{relative_path} contains forbidden text: {snippet}")

    validate_semantic_contracts(failures, parsed_toml)

    if failures:
        for failure in failures:
            print(failure, file=sys.stderr)
        return 1

    print(f"TOML parser: {', '.join(sorted(parser_identities))}")
    print(f"Agent framework check passed with {len(SEMANTIC_CONTRACTS)} semantic contracts.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

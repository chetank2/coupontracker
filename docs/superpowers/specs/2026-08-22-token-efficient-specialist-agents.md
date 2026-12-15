# Token-Efficient Specialist Repo Agents

Owner: CouponTracker orchestrator
Date: 2026-08-22
Product Intake provenance: user request for specialist agents, the
orchestrator-accepted Planner packet, and independent Tester blockers returned
against commit `1dd0576d381312d8970f7e4a14aec8d0ce8dc154`.

## Product Intake

User problem: CouponTracker documents specialist capabilities but broad agents
cannot select them as executable repo profiles, causing repeated discovery and
wasted tokens; the first validator also accepts contradictory subagent defaults.

User-visible outcome: orchestration can select compact, read-only specialists
whose graph-first and no-default-subagent rules are mechanically enforced while
Planner, Developer, and Tester retain their existing authorities.

Primary user/workflow: the CouponTracker orchestrator assigning bounded
investigation to repo-side specialists before or during the canonical Planner
-> orchestrator acceptance -> Developer -> Tester chain.

Acceptance criteria:

1. The exact 18-profile roster is selectable under `.codex/agents/` and every
   profile parses as TOML with `sandbox_mode = "read-only"`.
2. Every specialist remains advisory and cannot edit, stage, commit, approve,
   or bypass Developer as sole writer or Tester as sole acceptance authority.
3. Every profile requires `search_graph -> trace_path -> get_code_snippet`,
   targeted source fallback only for literals/config or insufficient graph
   proof, an MCP status, a four-call default graph budget, reuse of accepted
   evidence, no whole-repo/doc rescans, a bounded stop condition, and concise
   output.
4. Every specialist contains exactly one canonical marker:
   `Subagent policy: DISABLED_BY_DEFAULT; ORCHESTRATOR_EXPLICIT_ONLY.` The
   validator uses an allowlist invariant: that marker is the only permitted
   line containing subagent-policy tokens and rejects missing, duplicate,
   contradictory, affirmative, or double-negative alternatives.
5. Model routing remains terra/medium for bounded navigation, UI/visual,
   dataset, evidence, device, and release work; sol/high for architecture,
   extraction, AI/VLM, OCR, data, worker, refactor, regression, performance,
   security, and audit; xhigh only for Planner-marked HIGH/CRITICAL risk or a
   named unresolved proof gap.
6. The framework validator, explicit negative mutation proof, TOML parsing, and
   repository diff checks pass without touching `app/**`.

Non-goals: Android runtime agents, app behavior, extraction/save-gate changes,
Gradle or device testing, a Knowledge Agent, additional approval authorities,
unsupported TOML keys, automatic model selection, publication, PR, merge, or
branch cleanup.

Risk class: MEDIUM

Risk rationale: this changes durable repo-agent behavior and future discovery
cost, but every new specialist is read-only and the delivery authority chain is
unchanged. A weak validator could silently reverse the token policy, so negative
semantic proof is required.

Release target: local-only framework commits followed by independent Tester
verification of the exact commit tree.

Rollback or containment: in a separately reviewed local rollback, create revert
commits in exact reverse lineage order: first revert
`31c3f171811388493c8e30fb1162e8b47d0f7dd8`, then
`edacfe69e0d13b452511f3903e8ec2f9af983d2e`, then
`1dd0576d381312d8970f7e4a14aec8d0ce8dc154`. Each reversal must be a reviewed
revert commit that preserves unrelated worktree/index changes. Do not reset,
rewrite history, amend, rebase, or stash. Until publication is explicitly
authorized, the change remains contained to this checkout; preserve all branches.

## Scope And Routing

Exact roster: `repo_navigator`, `architecture_engineer`,
`extraction_pipeline_engineer`, `ai_vlm_engineer`, `ocr_parsing_engineer`,
`ui_state_engineer`, `ui_visual_accessibility_engineer`,
`data_migration_engineer`, `worker_runtime_engineer`,
`refactor_slice_engineer`, `dataset_annotation_engineer`,
`extraction_regression_engineer`, `evidence_observability_engineer`,
`performance_reliability_engineer`, `security_privacy_engineer`,
`release_engineer`, `code_health_auditor`, and `device_qa_advisor`.

Original implementation scope: the 18 `.codex/agents/*.toml` profiles,
`docs/agents/README.md`, `docs/knowledge-base/dynamic-memory.md`, and
`scripts/check_agent_framework.py`.

Corrective scope: `scripts/check_agent_framework.py` and this persisted spec
only. Explicitly out of scope: `app/**`, existing role TOMLs, other contracts,
tests, fixtures, generated artifacts, and unrelated dirty-worktree changes.

Graph-first token policy: prefer codebase-memory-mcp and use
`search_graph -> trace_path -> get_code_snippet`, then targeted source
confirmation. Search source directly only for literals/config or insufficient
graph proof. Record MCP status. Default to four graph calls. The canonical
machine-readable marker disables subagents by default and permits them only
when the orchestrator is explicit. Expand only for a named unresolved proof
gap. Reuse the accepted packet and stop
once entrypoint, path, owner, risk, and proof gap are established. Report only
concise new evidence and the handoff.

## Delivery And Evidence

Persisted spec path and revision:
`docs/superpowers/specs/2026-08-22-token-efficient-specialist-agents.md`,
revision 3 in the rollback-lineage corrective commit.

Repository and remote: `/Users/C/Documents/coupontracker-qwen`; local checkout
only, remote state not queried.

Starting branch and exact base SHA:
`feature/qwen-multi-coupon-extraction` at
`3d407154e0a56150c9124a48b2f04c5498c6e022` for the original specialist task.

Working branch and target base branch: reuse
`feature/qwen-multi-coupon-extraction`; no publication target base is selected.

Commit lineage, oldest to newest: original specialist commit
`1dd0576d381312d8970f7e4a14aec8d0ce8dc154`; validator/spec correction
`edacfe69e0d13b452511f3903e8ec2f9af983d2e`; machine-verifiable marker
correction `31c3f171811388493c8e30fb1162e8b47d0f7dd8` persisted revision 2; and
this revision-3 spec
correction as a separate child commit. None may be amended, rebased, reset, or
otherwise rewritten.

Publication requested: NO

Publication authorization: NOT REQUESTED. No push or PR action is authorized.

Merge authorization: NOT REQUESTED. Publication, CI, review, credentials, and a
local commit would not imply merge authority.

PR/CI/review/post-merge: out of scope. Required local checks are stdlib TOML
parsing when applicable, `python3 scripts/check_agent_framework.py`, explicit
negative mutation proof, `git diff --check`, exact staged manifest/diff review,
and `git diff --cached --check`.

Branch cleanup: PRESERVE unless separately authorized.

KB update required: YES — `docs/knowledge-base/dynamic-memory.md` records the
durable specialist framework behavior in the original commit.

Postmortem required: NO — this is a framework acceptance correction, not an
Android/runtime incident, failed extraction, data corruption, or release event.

## Tester Blockers And Correction Plan

Tester blocker 1: the validator searched for the positive substring
`spawn subagents by default`, so affirmative wording could satisfy the check.
The first correction still inferred English negation and could accept a
same-clause contradiction or double negative. Correction: replace all natural
language defaults with the exact canonical marker, allowlist every line that
contains subagent-policy tokens, and run explicit missing, duplicate,
contradictory, affirmative, and double-negative mutation cases.

Tester blocker 2: MEDIUM-risk framework intent was not persisted before the
original commit. Correction: persist this complete Product Intake with all
eight required fields, exact scope/routing, delivery lineage, authorization
state, rollback, KB/postmortem decisions, and correction evidence.

Bounded assumptions for non-material gaps: remote, CI, reviewer, and merge
policy are intentionally unknown because publication is not requested; this
does not affect the local-only corrective commit.

Materially missing intake that blocks work: none for local correction.

# Vault and measured coupon recovery together

Revision 1 · 15 December 2026 · CouponTracker team · HIGH risk · Local integration

## Product decision

The user asked to integrate the Vault changes at `5850f40d9` before continuing gallery work. People importing screenshots need one build that opens the current Vault and uses measured candidate recovery. Separate local heads prevent a meaningful check of the complete journey. As a returning user, I want to open the Vault, import a screenshot and check uncertain coupon fields without losing my existing data.

Carry forward [screen recovery revision 3 and its startup correction](2026-12-15-screen-state-recovery.md) and [measured layout recovery revision 9](2026-12-15-gemma-layout-performance.md). Preserve sharing feedback, the loading, error and resolved Vault states, missing coupon recovery, ticket styling, search and model setup. Preserve the API-specific launch navigation styling, DM Sans and both engineering histories.

## Boundaries and acceptance

- Preserve both parents. Only the shared theme and dynamic memory need combined content. Add this specification and an integration note. No new runtime behavior, migrations, model prompts, trust rules or save settings. Do not touch installed apps, data or other worktrees.
- Verify incoming files and first-parent changes against their Git objects. Check the launch theme chain and qualified navigation resources, startup and recovery host tests, the Java 17 debug unit suite, both debug assemblies, candidate invariants and whitespace. Retain test results, tree comparison and commit identity as evidence. No analytics changes.
- This is high risk because startup and extraction must coexist. Compilation includes the isolated launch test. Live startup, latency, field accuracy and reviewed saves are separate checks. Keep automatic save closed.

## Delivery and containment

Repository `chetank2/coupontracker`, remote `origin`. Work locally on `codex/gemma-layout-performance` starting from `44a44000c4940275e3ff8167fe7069047e77d1a2`. The user requested a local integration and the accepted plan limits it to a two-parent merge with `5850f40d929d5b6e15c2c8d82af2a25ad81a4aa9` as the second parent. Preserve all branches. Independent Tester verifies both parents, the exact tree and local checks. No publication requested or authorized. No PR, hosted CI, reviewer assignment, remote merge, deployment or device action in this phase.

Contain regressions by withholding the integrated build. Reverting the merge relative to parent one would require separate authorization. The stated UI tip defines the scope of “all”. No open intake questions block this local integration.

Persisted in `docs/superpowers/specs/2026-12-15-vault-gemma-integration.md` at revision 1.

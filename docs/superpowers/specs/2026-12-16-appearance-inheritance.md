# Inherit the selected appearance throughout coupon uploads

Revision 1 · 16 December 2026 · MEDIUM · CouponTracker team

## Request and outcome

The user reported that some screens stayed light after selecting Dark. A person who chooses Dark, Light or System in Settings should see that choice from the first app frame through Vault, Gallery reading, coupon review and back. Explicit settings override the device preference. System follows the device.

This request supersedes the forced-light upload and status-bar restoration rules in revision 12 of `2026-12-13-gallery-auto-save.md`. The other requirements of that revision remain in force.

## Scope and safety

Use the existing preference and app theme as the single owner of appearance and status icon contrast. Reading and review inherit it. Preserve layout, original image rendering, accessibility, navigation, editing and saving. No model, extraction, database or automatic-save changes. The separate recovery request is outside this change.

## Acceptance and containment

Exercise the actual upload form route with synthetic reading and review states, explicit Dark on a light device, Light on a dark device and System under both preferences. Verify background and status contrast. Run Java 17 unit tests, both debug assemblies, candidate invariants and whitespace checks. Independent testing covers isolated API 36 rendering and the Settings workflow. No personal images or telemetry required.

The orchestrator accepted this user intake for local work on codex/gemma-layout-performance from 8e131fd9047715820b7d71b032f16e1a6a30da1d. Preserve branches. No publication, PR, merge or release. Roll back by reverting this scoped change or restoring the previous signed APK through a separately approved update. No open product decisions.

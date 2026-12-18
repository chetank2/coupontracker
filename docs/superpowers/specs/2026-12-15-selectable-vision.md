# Selectable on-device vision and field verification latency

## Revision 1 · 15 December 2026 · Deferred field preparation

**Owner and provenance.** CouponTracker extraction and worker owners. The user's request covers Gemma latency and selectable compatible local vision models. The orchestrator accepted the Planner's first local change for field preparation.

**User problem and value.** Someone adding a screenshot through Gallery or Share may wait for a cold model health probe even when every crop can be read deterministically. As a user I want only necessary visual checks before reviewing and saving my coupons. A prior development run recorded warm preparation in 29 ms followed by four NOT_NEEDED field decisions. That run does not establish a cold latency saving.

**Workflow and outcome.** Settings controls availability. Gallery and Share use the existing layout, owned crops and OCR. Only crops requiring visual evidence request field preparation, then use the same bounded verifier. Unavailable evidence stays unresolved for review. Existing drafts, edits, queue states, and reviewed saves remain authoritative.

**Scope and architecture.** Keep candidate work serial. Move the existing session and revision preparation claim behind the first demand decision. Retain the durable worker for queued chains, bounded later-sibling recovery, ownership checks, lease and deadline renewal, cancellation and diagnostics. No new data or schema. No lock spans inference.

**Non-goals.** Preserve layout, hybrid verification, text extraction, exact-field authority, automatic-save gates and model inference contracts. Model import, download and selection require a later packet with a real synthetic image compatibility probe, preserving the default Gemma option and text support. No device run, broad corpus, settings changes, public release or speed claim here.

**Acceptance and evidence.** A deterministic upload records zero field health and inference calls. Invalid and mixed crops cannot start preparation. A later first demand prepares once, including on a cold gate. Recovery is bounded before eligible siblings. Persisted chains, replay, cancellation, busy and expired ownership stay safe. Confirm code and expiry uncertainty still demand verification, OCR and diagnostics remain intact, and review-only paths write no coupons. Use worker, scheduler and crop service tests, real Room leases, the Java 17 debug unit suite, both debug assemblies, pipeline invariants and whitespace checks. See the deferred field preparation postmortem in docs/knowledge-base/dynamic-memory.md.

**Risk and containment.** HIGH because changing when work runs can affect model admission and lease timing. Local development only. Independent exact-commit testing follows the isolated commit. Roll back that commit if demand, deadlines or safety regress. Existing queued workers remain supported.

**Delivery.** docs/superpowers/specs/2026-12-15-selectable-vision.md revision 1. Repository chetank2/coupontracker, origin. Start and work locally on codex/gemma-layout-performance at 375fe3e9f3c2882918062a658692ddd18f77801e. Preserve all branches. No publication or merge requested or authorized. No PR, CI, reviewers, merge method or post-merge activity in this phase.

**Open questions.** Device timing and compatibility of alternate models remain unverified. No material intake gaps for this change. Assume the existing readiness and recovery budgets remain sufficient.

## Revision 2 · 15 December 2026 · Compatible local vision

**Owner and provenance.** The user wants lower waiting time and a choice of compatible on-device vision models, including non-Gemma models. The orchestrator accepted the Planner's HIGH-risk B1 runtime packet after independent verification of revision 1. This revision expands the product scope beyond preparation timing.

**User story and outcome.** As a coupon owner I want to opt in to a local model through Settings, add screenshots through Gallery or Share, and review only evidence supported by my own coupon. The existing Gemma option remains the default. A text-only install cannot prove image capability.

**Workflow and plan.** B1 adds a bounded LiteRT-LM image backend to the private model service. A separate B2 change will offer download and import, test compatibility with synthetic images and activate only a supported selection. B2 should distinguish measured layout and field verification from a limited image-only offer line that may suggest an exact OCR match inside an already owned hybrid crop. Unsupported or failed cases remain safe for review. No customer image is required for a capability check.

**B1 architecture and impact.** Pin the Android library at runtime and isolate its reflective API. Send one scaled image and prompt through the existing descriptor, admission and deadline pipeline. Constrain the service to generated model names and per-digest cache directories in private storage. Reuse only the same engine, close it across backend changes and start an independent conversation per call. Accept bounded, strictly framed JSON or explicitly typed single lines. Invalidate stale runtime readiness. No UI, selection, installation, worker, database, field policy or save changes in B1.

**Evidence and acceptance.** Verify pinned signatures, fake engine image and prompt delivery, fresh calls, backend disposal, private paths, malformed and oversized responses, cancellation, timeouts and admission. Check Java 17 debug unit tests, both APK assemblies, release R8, packaged native libraries, dependency resolution, candidate invariants and whitespace. See the private image runtime postmortem in docs/knowledge-base/dynamic-memory.md. Efficacy and native device behavior remain unverified by host builds.

**Risk, release and rollback.** HIGH because a new native dependency and service lifetime can affect runtime isolation, memory and later eligibility. The local-only release target has no user-facing activation in B1. Contain regressions by keeping the adapter unselected and reverting the isolated change. No phone, broad corpus, publication, main integration, PR, merge, release or automatic saving. Preserve text models, mandatory crop evidence, review, default Gemma and all gates.

**Delivery.** docs/superpowers/specs/2026-12-15-selectable-vision.md revision 2, chetank2/coupontracker on origin. Start and work locally on codex/gemma-layout-performance at cb97c905b91fcaaae93424868c8606263294b156. Publication and merge are unauthorized. CI, PR metadata, reviewers, merge method and post-merge verification are outside this phase. Preserve branches.

**Open questions.** B2 owns compatibility classification, install and replacement cleanup, download limits and selection. Assume no model is compatible until checked. No material gap blocks the private backend.

## Revision 3 · 15 December 2026 · Select a verified vision model

**Intake and provenance.** The orchestrator accepted Planner B2 after independent B1 verification. The user wants lower upload latency and a choice of local vision models including non-Gemma models. No new phone campaign, automatic saving, broad corpus or publication is authorized.

**User story and workflow.** As a coupon owner, I want to choose a compatible private reader through Settings, import a trusted file or use a direct approved HTTPS link, see what passed the device checks and use it for supported tasks after Gallery or Share uploads. I can cancel, recheck, return to Gemma or remove my file. Preserve my global opt-out and my text model choice.

**Outcome and architecture.** Keep one atomic, digest-named LiteRT-LM vision slot in private storage. Check size, free space, container, integrity and device compatibility before activation. Test synthetic images through the same runtime and response contracts as live calls. Bind a selection generation through request admission and settlement. Check exact measured layout IDs and owned field roles only within verified capabilities. Offer-only models may point to one complete, eligible OCR discount line in an owned hybrid crop for explicit review. Keep existing text priority. No guessed geometry, unsupported fallback to another model, blind field assignment or new save authority.

**Failure and acceptance.** A failed check, broken model, stale result, conflicting evidence or unavailable capability must keep the existing safe review path. A failed replacement preserves the previous installation. Test restarts, cleanup, cancellation, strict probes, negative controls, stale generations, opt-out, ownership, unsupported routes and text priority. Verify Java 17 host checks, both debug assemblies, release R8, pipeline invariants and whitespace. Record the selection postmortem in docs/knowledge-base/dynamic-memory.md.

**Risk and rollback.** HIGH because switching readers affects native lifetime, privacy, classification and crop verification. Keep Gemma as default. Return to default in Settings for containment or revert this isolated change. No schema migration, change to existing text files or model data deletion outside the owned slot.

**Delivery.** Local development branch codex/gemma-layout-performance at 55ad62a13f233dc58c290292270c58b2ae5b4093. Origin chetank2/coupontracker remains untouched. No PR, CI, merge, branch deletion or deployment. Independent exact-commit host verification follows.

**Open questions.** Assume only device-tested roles can be enabled. No benchmark, real-phone compatibility or accuracy claim follows from a synthetic check. No material intake gap blocks local implementation.

**Lifecycle amendment.** Remove only the matching cached custom engine through the same bounded admission queue before deleting its files. On probe failure, cancellation, removal, deactivation or replacement, defer deletion if disposal is uncertain. Never bind an idle service just for cleanup or invalidate default Gemma health.

## Revision 4 · 16 December 2026 · Shorter default crop requests

**Owner and provenance.** The user asked for a generic latency fix after comparing readers on five Gallery inputs. The orchestrator accepted the extraction planner’s default Gemma transport change. The SmolVLM2 comparison remains separate.

**User problem and value.** When adding an image, users wait for Gemma to process OCR identifiers repeated in the header and four numbers on every row. Kotlin already uses the full rows for selection, validation and evidence.

**Workflow and scope.** After Gallery or Share obtains an owned crop and binds field roles, shorten only the final default Gemma field request. Send each eligible alias and its exact prepared text once in order, preserving gaps. For repeated text or uncertain structure preserve the previous formatting. Keep the full request and original budgeting in memory.

**Non-goals.** Keep eligibility, layouts, image-only checks, custom readers, field prompts, parsers, evidence ownership, leases, timeouts, manual review and save policy unchanged.

**Acceptance.** Capture the runtime request before and after the change. Verify a shorter unique-row payload, exact input identity and cancellation, and fallback for ambiguous, unsafe or invalid data. Check budget, provenance, rejection of unknown aliases and conflicting role assignments. Run Java 17 host tests, both debug assemblies, candidate invariants and whitespace checks. Measure actual latency separately on the isolated phone build.

**Risk and containment.** HIGH because model responses could change even with an unchanged schema. Preserve review on uncertainty and all automatic-save gates. Roll back by reverting this isolated change. No model, data or schema migration.

**Delivery.** Local commit only on codex/gemma-layout-performance from dafbddccce11f91f95ce565fbc123ae2388413ce in chetank2/coupontracker. No publication or changes to main. Independent host and phone tests follow.

**Open questions.** Real latency and output quality require a controlled phone comparison. No material ambiguity blocks the local change.

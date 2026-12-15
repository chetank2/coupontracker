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

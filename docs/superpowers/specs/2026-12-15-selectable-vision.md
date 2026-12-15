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

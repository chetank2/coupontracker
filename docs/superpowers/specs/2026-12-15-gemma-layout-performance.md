# Gemma layout performance and measured recovery

Revision 1 · 2026-12-15 · CouponTracker orchestrator · HIGH risk

Phone users need the entire visible coupon when the deterministic layout
has no owned crop. The user asked to repair boundary validation and reduce
Gemma latency. The previous five development screens exercised an extra
diagnostic call only, averaging 28.19 seconds. All returned parsed seeds,
but none produced a usable measured proposal.

## Acceptance

Keep the one-shot layout request, strict v2 response, original image transform,
closure, peer, ownership and save guards. Rank nearby measured edges for
approximate outer boxes independently of the OCR interior search. Reject
ambiguity and preserve typed failure. No merchant, fixture or coordinate rules.
Measure seeds, selected pixel boundaries, rejection reasons and timing on the
same five, with matched model and device. Compare all five valid generations,
mean and median latency, target overlap, unsafe proposals and call count.
Distinguish diagnostic results from actual recovery. Check natural fallback
on available controls and require independent fresh screenshots before any
future rollout. Keep all automatic-save flags closed.

## Delivery

Local commit only on codex/gemma-layout-performance from 3f0e569ff33c9337aef9d1f6febe186ea9f56fbf.
Revert this isolated commit if pipeline safety or performance regresses.
No changes to owner data, model, budgets, Room, OCR behavior or release gates.

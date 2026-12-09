# Bounded Gemma Layout Recovery and Corpus Acceptance

**Date:** 2026-08-21  
**Status:** In implementation  
**Scope:** Candidate-first layout recovery, crop field authority, and the
41-original screenshot corpus

## Outcome

Keep the deterministic fast path, but let one full-image Gemma call recover a
rough search area when deterministic proposals cannot represent the coupon.
Raw model coordinates never become ownership proof. Pixels measure the actual
surface, crop OCR supplies exact text, Gemma assigns semantic roles to stable
crop OCR span IDs, and validators decide save or durable review.

```text
FAST PATH
OCR hints + pixels + contours + repetition
-> measured candidate -> ownership validation -> crop

RECOVERY PATH
unresolved layout
-> one Gemma rough-seed request per session/layout revision
-> exact transform back to original pixels
-> deterministic boundary refinement
-> ownership and contamination validation -> crop

FIELD PATH
clean crop -> OCR exact spans -> Gemma role-to-span IDs and states
-> deterministic projection -> bundle validation -> save/review

FAILURE PATH
malformed/unrefinable/contaminated recovery -> visible review or user crop
```

## Non-negotiable rules

1. Rough seeds are transient, non-owning search hints.
2. Gemma confidence never affects ownership or save eligibility.
3. Proposal classification and seed recovery use distinct schemas but share one
   durable one-request reservation per layout revision.
4. A crash after reservation consumes the request; process death cannot repeat
   expensive inference.
5. Field Gemma never runs on a contaminated crop and returns span roles/states,
   never exact coupon values.
6. Exact values are copied only from persisted candidate-crop OCR spans.
7. Absolute expiry uses crop OCR. Relative **days** require reliable source
   timestamp evidence. Relative **hours** remain `UNKNOWN`, null, review-only,
   and zero-write.
8. No brand, screenshot, corpus-value, fixed-grid, or magic-coordinate routing.
9. Legacy coordinate parsers, crop preparers, debug JSON, and run-path strings
   cannot establish candidate-first ownership.
10. Auto-save rollout gates remain unchanged.

## Independent implementation tracks

### Track A - VLM contracts and strict parsing

Owns request routing, inference transform/artifact, proposal-ID schema,
rough-seed schema/parser, prompt separation, and focused parser/contract tests.
It does not edit workers, persistence, geometry algorithms, or the model
gateway.

### Track B - Deterministic seed refinement

Owns mapping validated seeds to source pixels, bounded search windows,
original-resolution closed-surface measurement, duplicate/near-full rejection,
OCR evidence association, peer-overlap invalidation, and geometry tests. It
does not let the seed type construct a candidate or ownership object.

### Track C - Durable one-shot orchestration

Owns the per-session/per-layout-revision reservation and
`LayoutResolutionWorker` routing. The immutable request kind is either
`PROPOSAL_ID_CLASSIFICATION` or `ROUGH_SEED_RECOVERY`; only one may be consumed
for a revision. It handles process death, cancellation, and safe review without
changing timeouts or adding another worker.

### Track D - Crop OCR semantic projection

Owns stable crop OCR evidence IDs, role-to-span/state projection, extraction
integration, contamination precondition, exact OCR value projection, and
expiry rules. It does not allow Gemma-returned text into candidate fields.

### Track E - Original corpus acceptance

Creates a SHA-pinned, test-only oracle and runner for all 41 originals described
in `screenshot-corpus-index.md`. It validates 41/41 source identity, 23 numeric
geometry originals, 17 field-only originals without claiming geometry truth,
and one negative control. Relative-hour originals are a separate safety stratum
requiring `UNKNOWN`, null, review, and zero writes. Corpus values remain test
data and never enter production prompts or routing.

### Track F - Metamorphic acceptance

Generates temporary test-only derivatives for scale, rotation, chrome, card
reorder, neighbor insertion, background code/expiry replacement, partial
neighbors, contrast, modal, and carousel clipping. Results are reported outside
the 41-original denominator.

## Integration order

1. Freeze contracts and invariants.
2. Implement Tracks A and B independently, then compile together.
3. Implement Track C against the frozen A/B APIs.
4. Implement Track D after candidate geometry is stable.
5. Implement Track E and freeze its oracle API.
6. Implement Track F against the read-only oracle.
7. Run focused tests after each merge, then full Java 17 unit tests, debug
   assembly, Android-test compilation, invariant checks, and diff checks.
8. Run the 41-original corpus through the installed production pipeline on a
   physical device, capturing source SHA, model identity, request kind/revision,
   lease outcome, candidate/crop/field evidence, and complete pre/post Coupon
   row snapshots.

## Acceptance

- 41/41 originals load and match their SHA; no duplicate stratum membership.
- 23/23 numeric originals have one-to-one candidate/oracle matching.
- 17/17 field-only originals are judged only after independently owned crops.
- The negative control creates no owning candidate or Coupon write.
- Zero full-image ownership, partial promotion, cross-card field association,
  layout-stage writes, duplicate writes, or relative-hour normalization.
- Every committed exact field references accepted candidate-crop OCR evidence.
- Seed recovery runs no more than once per session/layout revision and raw seed
  coordinates have no persistence path.
- Gemma field labeling never executes on a contaminated crop.
- Device evidence is reported separately from local compilation and tests.

## File ownership during implementation

The main integrator owns shared documentation, `CandidateLayoutProposalEngine`
integration, DI, invariant scripts, and final verification. Parallel agents own
only their listed tracks. Before staging, compare the actual changed-file/hunk
manifest with this ownership map; do not stage the pre-existing dirty worktree
blindly.

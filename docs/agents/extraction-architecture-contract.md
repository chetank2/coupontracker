# Extraction Architecture Contract

This document is the canonical architecture and safety contract for every
CouponTracker extraction change. Role files and workflow docs must reference it
instead of copying its inventories. Confirm current Kotlin source and runtime
evidence before applying it to a specific task.

## Scope

These rules govern extraction-derived `Coupon` mutations, including initial
save, worker and merge updates, repository insert/update/save-or-merge paths,
stale-value preservation, candidate transitions, and legacy extraction
adapters. Accepted product-owned manual create/edit, explicit user import, and
migrations are exempt unless they consume extraction-derived fields or the
accepted packet explicitly governs them. The exemption never weakens
extracted-field, repository, candidate, legacy, or full-image guards.

## Canonical Pipeline

All input channels converge on one durable typed intake contract:

```text
scanner | gallery/upload | Smart Capture | share | PDF | batch | detected crop
-> durable typed intake item
-> durable processing session
-> global OCR and layout proposals
-> persisted candidate with owned durable crop
-> crop OCR exact text and crop-scoped VLM visual states
-> versioned candidate evidence bundle
-> bundle validation and rollout eligibility
-> guarded idempotent Coupon commit or typed safe failure/recovery
-> presentation
```

The coordinator owns orchestration. Workers remain thin, resumable stage
executors. UI/ViewModels present typed state and invoke use cases; they do not
decide extraction trust. No channel may create a parallel authoritative writer
or fall through to a legacy writer after candidate processing accepts intake.

## Authority

- Geometry detectors may propose measured regions. VLM owns layout,
  foreground/candidate ownership, visual field states, and visually grounded
  absence. It may adjudicate stable proposal IDs. During unresolved-layout
  recovery only, a dedicated VLM contract may emit normalized rough search
  seeds; those values are never candidate bounds or ownership proof.
- Crop OCR or other candidate-scoped visible evidence owns exact field text.
  Model text cannot invent or independently authorize a redeem code.
- Rules and normalizers may transform supported evidence deterministically.
- Versioned bundle validation, eligibility policy, and repository guards own
  trust and mutation permission.
- Processing sessions, leases, candidates, retries, and failure reasons are
  typed control state, not field evidence or product Coupons.
- Global OCR, debug strings, confidence alone, and
  `FULL_IMAGE_SENTINEL` are proposal/diagnostic evidence only. They never own a
  candidate and never connect directly to Coupon persistence.

## Authoritative Mutation Proof

Before any extraction-derived Coupon mutation, the active path must prove all
of the following for the same candidate and current revision:

1. durable session and candidate identities;
2. measured candidate bounds and positive ownership;
3. a durable owned crop, never silently replaced by the source image;
4. crop OCR and candidate-scoped field evidence;
5. an accepted versioned evidence bundle without cross-candidate field mixing;
6. an eligible rollout decision; and
7. transactional idempotency protection.

The same proof applies to initial save and every later merge or repository
write. A downstream rejection cannot repair an earlier unsafe mutation.

## Safe Failure And Recovery

Missing crop, missing/ambiguous ownership, mixed regions, unknown states,
malformed or unavailable model work, invalid bundles, and stale or duplicate
delivery produce typed safe failure or durable review/recovery with zero Coupon
writes. `NO_CODE_NEEDED` and `NOT_VISIBLE` are valid only when positive
candidate-scoped evidence grounds the absence; `UNKNOWN` is not absence.

Recovery may retry bounded generic geometry/proposal work or request an
explicit user crop. It must not fabricate a candidate from the full image,
blend fields across candidates, create a synthetic review Coupon, or hide a
failed session. Worker `SUCCESS` may mean failure handling completed; product
presentation must use the typed session/candidate outcome.

### Bounded VLM layout recovery

The normal path remains deterministic proposal generation followed, when
needed, by Gemma classification of stable proposal IDs. If that path cannot
represent a trustworthy surface, one durable request may instead ask Gemma for
rough normalized regions for the whole layout revision.

- Proposal-ID classification and rough-seed recovery are distinct request
  kinds and share one durable one-request reservation per session and layout
  revision. A crash after reservation consumes that allowance.
- A rough seed is transient search input only. It cannot construct or persist a
  candidate, crop, boundary proof, ownership proof, or field evidence.
- Model confidence is diagnostic/ranking metadata only.
- The exact inference bitmap transform is retained, and seeds are mapped back
  through that transform before original-resolution pixel refinement.
- Only a newly measured, closed visual surface may enter candidate fusion.
  Near-full-image, malformed, duplicate, contaminated, or unrefinable seeds
  route to durable review/user crop with zero Coupon writes.
- Field Gemma never runs on a crop that fails contamination and single-bundle
  validation.
- Candidate-first mutation gates reject debug JSON, legacy normalized model
  coordinates, and extraction run-path strings as ownership authority.

## Rollout And Automatic Save

`SHADOW` writes zero Coupons. Review-only paths resolve through explicit user
action. Automatic single- or multi-candidate save gates remain closed for
ordinary integration work. Opening a gate requires a separately accepted
gate-opening task, existing independent corpus and device evidence, explicit
eligibility criteria, rollback/containment, and later Tester verification.
Planner permission alone is insufficient.

## Prohibited Shortcuts

Do not add brand/screenshot branches, magic crop percentages, regex or phrase
piles, threshold/timeout tuning as a root fix, prompt-only authority changes,
debug-string business state, hidden fallbacks, synthetic review Coupons, or
parallel intake/save paths. Do not mark `VISION_VERIFIED` because a model ran.
Do not move Room entities, DAOs, workers, model adapters, or legacy fragments
without an accepted migration/refactor slice and its required proof.

# Repeated Grid Role and Layout Contract Postmortem

## First loss

The surface composer used OCR semantic coherence to decide both coupon role and
geometry. A fully measured interior card with weak OCR therefore became a
`FRAGMENT`; selection then mapped the complete unresolved card to
`PARTIAL_ONLY`. Gemma could also return a partial label that downgraded an
interior complete measurement. These were authority errors: text/model role
uncertainty was changing measured enclosure state.

## Root correction

- Four-side enclosure and viewport clipping remain geometric facts.
- `visualRoleSupported` carries coupon-role corroboration separately.
- Complete unresolved or ambiguous regions are `REVIEW_REQUIRED`; only typed
  viewport-edge partial cards are `PARTIAL_ONLY` exclusions.
- `RepeatedGridCouponRolePolicy` is pure and generic. It changes only role
  support for an existing proposal when direct full-surface closure, a
  nonoverlapping similar peer lattice, and candidate-local offer/redemption OCR
  structure all exist.
- A single direct `VISUAL_SURFACE` measurement may become boundary-valid only
  through this composite proof. The proof records `compositeGridSupported` but
  does not add a second detector origin: `boundaryOrigins` remains the origin
  that actually measured the rectangle.
- Topology collapses only same-type, high-IoU (at least 0.90) duplicate
  measurements of one surface. Every original member keeps its own bounds and
  provenance and receives the same composite role result, so later fusion may
  choose either measured jitter variant. Any remaining positive overlap between
  topology surfaces still rejects the entire lattice.
- The local grammar requires a generic promotion plus a redemption-specific
  cue (`Claim`, `Redeem`, `Apply`, `Copy`, `Activate`, expiry, no-code state, or
  a bounded standalone alphanumeric code). `Buy`, `Shop`, and `View` cannot
  authorize a coupon crop by themselves.
- A pixel-derived content viewport removes uniform edge chrome before
  completeness classification. Bounded edge-measurement tolerance keeps
  surfaces ending at that viewport partial when an edge scan settles one or
  two pixels inside the transition.
- The grid policy cannot create/resize bounds, add boundary provenance, or
  provide exact fields. Crop OCR and downstream validation retain authority.
- Clipped bottom peers remain non-owning exclusion zones.
- Gemma layout adjudication uses strict version 2 ID-only classification JSON.
  Runtime preparation completes under its existing preparation deadline before
  response generation begins under the existing response deadline.

## Negative safety cases

Overlapping rectangles, missing full-surface closure, product/image-only peers,
missing candidate-local redemption structure, clipped peers, unknown IDs,
duplicate/missing IDs, wrong contract versions, coordinate output, and exact
coupon-field output cannot authorize ownership or saving.

## Evidence and remaining risk

Focused JVM tests cover the policy and metamorphic invariants, composition and
selection mapping, captured two-column OCR spans including the observed
third-row duplicate jitter, pixel-derived edge chrome,
two bottom partial exclusions, strict parser behavior, and crop-recovery state handling.
The repository invariant checker and whitespace checks must also pass. Physical
device corpus proof remains a separate Tester gate; automatic-save gates remain
closed until that evidence passes.

Complete-JSON early cancellation was investigated but not implemented. The
resolved MediaPipe 0.10.27 typed streaming/session classes use Java 21
classfiles, while this app requires Java 17. A new reflection bridge was out of
scope, so response deadlines and synchronous generation remain unchanged.
Difficult-layout latency is a known follow-up risk.

## Second device topology correction

The second run proved that role-level duplicate handling alone was too late.
Fast proposals still contained a broad partial parent, a high-IoU cell jitter,
six intended complete cells, a shortened bottom-right rectangle, and a rejected
bottom-left search with measured left/right rails. Passing all of those rows
directly to role/fusion allowed non-cell surfaces to poison the grid.

`RepeatedGridTopologyPolicy` now runs before role and fusion. It is pure and:

- chooses one unchanged canonical measurement for a same-type cell cluster only
  when every pair has IoU 0.90 or greater and shares non-empty candidate-local
  OCR evidence;
- selects a strictly dominant, internally nonoverlapping consistent component,
  so an orphan cannot poison the grid core;
- uses per-column peer height and pitch plus the pixel-derived viewport to
  downgrade a shortened next-row rectangle to a non-owning bottom exclusion;
- infers an `INVALID_MEASURED_BOUNDS` left exclusion only from measured
  left/right rails, a directly measured right partial's row top, local OCR
  occupancy, and the same peer/viewport proof;
  and
- suppresses a broad partial parent only when it contains at least two
  positively measured complete core children.

The rejection record preserves source-scaled pixel side positions. Inferred
geometry uses measured left/right, the right partial's row top, and
`viewport.bottom`; rejection top/bottom are ignored and the OCR seed only proves
that the search crossed the viewport. An inferred exclusion is rejected
if it overlaps any complete core surface. It has no boundary provenance and
remains `PARTIAL_BOTTOM` with `boundarySupported=false`. Other rejection reasons
and missing rails remain blocked. The exact second
device regression resolves six complete composite candidates and two bottom
partial exclusions, with neither broad parent nor jitter duplicate in the final
graph. Lower-IoU cross-card overlap remains untrusted.

Same-cell normalization is deterministic complete-link grouping, not greedy
geometry deduplication. Two highly overlapping surfaces with disjoint OCR
evidence remain separate and fail closed. Likewise, an A-B-C overlap chain
cannot collapse into one cell unless every pair shares identity and meets the
IoU threshold.

## Strict inferred left-bottom exclusion

The live left rejection's top position was an invalid internal divider near
`y=1833`; using it would overlap the preceding complete card. The topology
policy now ignores rejection TOP/BOTTOM for this inference. A left
`PARTIAL_BOTTOM` exclusion exists only when a directly measured downgraded
right partial supplies row top, the rejection supplies measured left/right
rails, an aligned dominant left column exists, candidate-local OCR occupies the
rails below peer top, the viewport clips the row, and the inferred rectangle
does not overlap complete core geometry.

The inferred exclusion uses measured left/right, peer row top, and
`viewport.bottom`. It has no direct measurement, boundary provenance, role,
ownership, crop, field, verification, or save authority. Missing peer,
occupancy, rails, clipping, or an unrelated rejection reason fails closed.

## Repeated-row boundary agreement follow-up

A complete row card can still be measured too tightly when an inner divider or
expiry/body panel closes before the outer coupon surface. Replacing its bounds
with a neighboring card would be unsafe because repetition is structural
context, not positive ownership proof.

The correction uses qualifying fully measured horizontal peers only to build a
bounded original-resolution search window. It runs only when the target's
required evidence crosses its bounds or its vertical edges are materially
inset from a peer; aligned rows are not remeasured. The target changes only when
a fresh pixel measurement closes all four sides as `FULL_SURFACE`, stays inside
the search window, and contains the target's own required evidence. A partial
next row remains an exclusion, and no peer rectangle is synthesized as output.

The physical retest exposed one missing acceptance condition: PUMA's retry
returned another `FULL_SURFACE` internal rectangle only a few pixels from the
original and still materially below its Bombay row peer. Because the retry was
triggered by that peer inconsistency, closure and envelope containment were not
enough. The policy now also requires the fresh result to remove the material
top/bottom inset. No measurement, invalid closure/envelope, or a still-inset
measurement invalidates boundary support and marks the proposal unresolved for
review; it cannot fall back to the original truncated complete rectangle.

# Manual Device Coupon Upload Report

Date: 2026-08-17  
Device: Moto G82 5G (`ZD2226NNY9`)  
App: debug `1.1.29` (`versionCode=10129`)  
Pipeline: configured and effective `AUTHORITATIVE_REVIEW_ONLY`, `candidate-v2`

## Test boundary

The user performed the production UI path:

```text
Home -> Add Coupon -> Upload screenshot -> Android photo picker -> select -> Done
```

The observation window began at 19:19:24 IST. After the upload, collection was
read-only: no retry, crop, setting, database, preference, or result mutation was
performed.

## Input identity

The selected image is a 1080x2400 PNG containing a foreground `UNI GOLDX CARD`
modal (`Zero Forex Card`, `NO CODE NEEDED`, `CLAIM NOW`) over a multi-card
voucher screen.

- Source and durable-intake SHA-256:
  `c0e3d4fcdce7ba9b50a92fb9600f287137386494529b01416c5beb4a8151cdb3`
- Picker URI suffix: `media/1000105788`
- Intake batch: `ff65cea5-e354-49ab-a267-ca18c5f4ffae`
- Intake item: `9383bf20-33d0-494b-af06-20027e4bc4ff`
- Processing session: `4b9b8b74-8eb5-4dff-82bf-8d5aebc1e08b`

The intake batch completed and the item reached `SUBMITTED`. The persisted
source and intake files have the same hash, ruling out picker-copy or source
corruption as the first loss.

## Persisted delta

| Evidence | Baseline | After upload | Delta |
| --- | ---: | ---: | ---: |
| Coupons | 4 | 4 | 0 |
| Processing sessions | 122 | 123 | +1 |
| Candidates | 184 | 185 | +1 |
| Intake batches | 3 | 4 | +1 |
| Intake items | 3 | 4 | +1 |
| Global OCR spans | 3,764 | 3,846 | +82 |
| Boundary-evidence rows | 5 | 6 | +1 |
| Crop OCR spans | 588 | 588 | 0 |
| Candidate field-evidence rows | 127 | 127 | 0 |
| Stage events | 45 | 49 | +4 |
| Stage leases | 13 | 15 | +2 |

The Coupon table retained the same count and maxima (`createdAt=1785123950349`,
`updatedAt=1786178029503`). The session persisted zero coupons and linked no
candidate to a Coupon.

## Stage evidence

| Stage | Outcome | Latency | Evidence |
| --- | --- | ---: | --- |
| Source persistence | `SUCCESS` | 33 ms | Stable source hash recorded |
| Global OCR | `SUCCESS_WITH_RESULT` | 329 ms | ML Kit, 82 bounded spans |
| Layout | `SUCCESS` | 704 ms | Safe completion with unresolved ownership |
| Gemma layout diagnostic | `DISABLED` | 3 ms | `VLM_DISABLED`; no inference start |

`CandidatePipelineWorker` and `LayoutResolutionWorker` completed successfully.
That WorkManager result means failure handling completed, not that extraction
succeeded. No crop-verification or commit worker was scheduled. A
`CandidateSessionDeadlineWorker` remained enqueued.

There was no Gemma runtime-start, response, or completion event in the capture.
Session metadata says `gemmaAttempted=true` only because the adjudication call
reached its enable check.

## First-loss analysis

The earliest capability loss was proposal generation:

1. `HybridCouponDetector` rejected the bundled stage-one detector as a 792-byte
   placeholder and disabled contour-based detection.
2. OCR still found five regions and the visual fallback proposed one surface.
3. The only persisted proposal was typed `CARD`, not foreground `MODAL`, with
   exact bounds `(46,903)-(813,2043)`, width 767 and height 1,140.
4. Visual inspection places the modal border at approximately
   `(272,919)-(809,1590)`, width about 537 and height about 671. The proposal
   extends roughly 226 pixels into the left background and 453 pixels below
   the modal, covering unrelated background/expired-voucher content.
5. Fusion therefore persisted `boundaryValidated=false`,
   `ownershipAmbiguous=true`, and rejection
   `BOUNDARY_OR_OWNERSHIP_AMBIGUOUS`.

Gemma was the next blocked recovery stage. The 3,136,226,711-byte model was
installed and the health record reported `READY` / `Vision inference completed`,
but the independent secure verifier-enable flag was false. Settings displayed
the runtime as Ready without exposing an enable switch. Thus installed,
runtime-ready, and enabled were contradictory control-plane states.

Even after enabling Gemma, this input still requires an accurate measured modal
proposal: the current Gemma contract may adjudicate supplied proposal IDs but
must not invent replacement coordinates.

## OCR authority and provenance

OCR itself did not fail. Bounded spans included the foreground values `UNI`,
`GOLDX`, `CARD`, `Zero`, `Forex`, `Card`, `NO`, `CODE`, `NEEDED`, `CLAIM`, and
`NOW`. Correctly, those full-image spans did not authorize a Coupon write after
ownership failed.

The run also exposed a separate provenance defect. The candidate stored 11 OCR
references shaped as:

```text
<sessionId>-global-29
```

Persisted global spans are shaped as:

```text
<sessionId>-r0-global-29
```

An exact database join matched 0 of 11 candidate references. Adding the missing
`r0` segment matched all 11 intended spans. This does not justify saving the
candidate, but it breaks durable evidence identity and would prevent strict
candidate-to-span provenance validation.

## Terminal state and UI

The session reached `REVIEW_REQUIRED` / `LAYOUT_UNRESOLVED` with one complete but
ambiguous candidate and zero writes. Home showed the source thumbnail as
`Needs crop selection` with `Open`, `Retry`, `Crop`, and `Dismiss`. No app crash
or ANR occurred.

The deadline worker remaining enqueued is a lifecycle risk. Earlier observed
sessions reached recoverable review and were later rewritten to `FAILED` by the
deadline path. A deadline must not overwrite a terminal recovery state.

## Prioritized scalable fix directions

1. **Restore a real proposal ensemble.** Ship and integrity-test the actual
   detector artifact, or remove the dead source from production configuration.
   Add generic foreground-surface proposals based on rectangle edges, dimming,
   z-order, containment, and OCR clusters. Do not add merchant rules.
2. **Make model availability one typed control state.** Represent installed,
   health-checked, user-enabled, and policy-eligible separately. Settings must
   display the effective state and provide an explicit enable control; `Ready`
   must not imply enabled. Log requested, gate-passed, inference-started, and
   inference-completed as distinct events.
3. **Centralize OCR evidence identity.** One revision-aware ID factory must be
   used by proposal generation and persistence. Reject candidate persistence
   when any referenced span does not exist for the same session and layout
   revision. Add Room and end-to-end join tests.
4. **Protect recovery state transactionally.** Cancel or no-op deadline work
   once a session reaches `REVIEW_REQUIRED` or another terminal state. The
   deadline update must predicate on active statuses and current revision.
5. **Add this structural fixture to device acceptance.** Assert a measured
   foreground modal proposal, actual Gemma start/completion when enabled, owned
   crop OCR, explicit no-code state, zero background-field leakage, and zero
   writes whenever any gate fails.

Auto-save gates should remain closed until these checks pass on a physical
device.

## Evidence paths

- Baseline database, WorkManager, preferences, and model metadata:
  `/private/tmp/coupon-manual-upload-20260817-1918/baseline/`
- Post-upload database, WorkManager, source image, UI, and preferences:
  `/private/tmp/coupon-manual-upload-20260817-1918/after/`
- Continuous device log:
  `/private/tmp/coupon-manual-upload-20260817-1918/continuous-logcat.txt`
- Settings Ready-state screenshot:
  `/private/tmp/coupon-userpath-20260817-185753/ui/12-settings-before.png`

These `/private/tmp` artifacts are local test evidence and are not checked into
the repository.

## 2026-08-18 remediation status

The generic correction is implemented behind `candidate-v3`; authoritative
auto-save release gates remain closed.

- Detector assets now expose a typed `AVAILABLE`, `PLACEHOLDER`, `MISSING`, or
  `INVALID` state. Bundled undersized artifacts are explicitly unavailable.
- A pixel-only foreground-surface proposer measures rectangle edges and scene
  dimming independently of OCR and the placeholder detector. Gemma classifies
  only stable measured IDs. One bounded original-resolution pixel refinement
  may run after Gemma assigns a foreground role; Gemma supplies no coordinates
  or coupon text.
- Gemma control is `ENABLED`, `DISABLED`, or `UNAVAILABLE` with typed reasons.
  Settings exposes its effective state and enable switch. Stage events separate
  the Gemma gate from inference outcome.
- OCR IDs use `<sessionId>-r<revision>-global-<index>` everywhere. Candidate
  persistence checks all references against the same revision's inserted spans
  within the owning Room transaction.
- Deadline work carries its expected revision, mutates only active statuses,
  and is cancelled after session finalization. It cannot replace
  `REVIEW_REQUIRED` with `FAILED`.

Local tests cover these contracts. Physical-device replay must still prove the
exact modal bounds, actual Gemma start/completion, crop OCR, and zero background
leakage before this input is called successfully extracted.

### Tester-blocker correction

The first pixel-only implementation still selected the nested lower panel at
approximately `(270,1270)-(803,1576)` in its production downsampled path. The
outer modal top edge is materially weaker than the nested panel dividers; a
720-pixel, interpolated analysis image erased that edge and left only the
stronger inner rectangle. The bounded analysis edge is now 1200 pixels and uses
edge-preserving scaling. The production generator regression on the exact
SHA-256 fixture resolves the outer modal with at least 0.85 IoU and retains the
header under generic background replacement.

Post-Gemma measurement is tightening-only by default: a refined rectangle must
remain inside its measured parent unless an explicit bounded halo is supplied.
Gemma gate evaluation now precedes annotation/adjudication. Denied gates carry a
typed `GemmaVisionBlockReason`, persist `DENIED` plus `NOT_STARTED`, and never
claim an allowed gate or inference start.

The exact fixture is reproducible from the tracked test corpus at
`app/src/test/resources/fixtures/foreground_modal_over_background_cards.jpg`;
its adjacent JSON annotation owns the SHA-256, source dimensions, expected
foreground-modal bounds, completeness, excluded background regions, and
zero-auto-write expectation. Tests no longer depend on the ignored root copy.

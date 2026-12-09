# Phone Corpus Production-Pipeline Report — 2026-08-24

## Scope and claim boundary

This report records one frozen 65-image run through the production intake and
candidate-processing path on a Moto G82 5G. It is an installed-artifact and
physical-device result. It is not clean-commit release proof because the shared
worktree contains extensive pre-existing modified and untracked files.

No merchant names, expected codes, dates, offers, or screenshot-specific
coordinates were used to change production behavior. The run was diagnostic
only. The app remained in `AUTHORITATIVE_REVIEW_ONLY`, no candidate was approved
or manually cropped, and production source was not edited during execution.

## Frozen environment

- Device: Moto G82 5G, serial `ZD2226NNY9`
- App: version `1.1.29`, version code `10129`
- Installed APK SHA-256:
  `1cfe40eb8dca812bfa5e22c441400e93a9b2ccd336dd25fc0cf801aded84be33`
- Gemma model SHA-256:
  `a7f544cfee68f579fabadb22aa9284faa4020a0f5358d0e15b49fdd4cefe4200`
- Tesseract data SHA-256:
  `8280aed0782fe27257a68ea10fe7ef324ca0f8d85bd2fd145d1c2b560bcb66ba`
- Pipeline mode: `AUTHORITATIVE_REVIEW_ONLY`
- Input set: 65 SHA-unique images, 63 PNG and 2 JPG, approximately 36 MB

## Result summary

The pipeline is safe against unsafe writes in this run, but it is not working
well enough to be called production-ready.

| Measure | Result |
| --- | ---: |
| Sources durably persisted | 65 / 65 |
| Global OCR stages succeeded | 65 / 65 |
| Bounded OCR spans | 4,334 |
| Terminal sessions | 65 / 65 |
| Sessions ending `REVIEW_REQUIRED` | 65 |
| Sessions ending `LAYOUT_UNRESOLVED` | 60 |
| Sessions ending `CANDIDATE_REVIEW_READY` | 5 |
| Persisted candidates | 96 |
| Candidates reaching crop OCR | 7 |
| Candidates with field evidence | 7 |
| Candidates becoming `VALIDATED` | 1 |
| Coupon rows created | 0 |

Candidate types were 49 `CARD`, 10 `MODAL`, 4 `PARTIAL_CARD`, 32
`FULL_IMAGE_SENTINEL`, and 1 `NON_COUPON`. Final candidate states were 91
`REVIEW_REQUIRED`, 3 `PARTIAL_ONLY`, 1 `REJECTED`, and 1 `VALIDATED`.

The single validated candidate ended with `AWAITING_USER_CONFIRMATION`. Zero
Coupon rows is therefore expected in review-only mode. This run did not test a
user review-and-save action and cannot prove successful end-to-end saving.

The SHA-only reference join covered 41 unique cases: 23 with numeric geometry
oracles, 17 with field-only expectations, and one negative control. The other
24 device images have no independent oracle and are safety/exploratory evidence
only; this report does not claim field or geometry accuracy for them.

## First loss: request failure poisoned global Gemma health

Gemma was usable for D001 through D006. D007 returned a typed request output
failure:

```text
GemmaVisionGenerationException
code=FRAMING_INVALID
outcome=MALFORMED
requestKind=MEASURED_CLASSIFICATION
```

The runtime recorded that request-scoped malformed response as global
`FAILED`. Every unresolved case from D008 through D065 was then denied with
`HEALTH_CHECK_FAILED` before Gemma inference began.

| Gemma layout event | Count |
| --- | ---: |
| Layout requested | 64 |
| Inference started | 6 |
| Full-image layout success | 5 |
| Malformed request failure | 1 |
| Later requests denied by health gate | 58 |

This is the dominant corpus-wide defect. The later 58 outcomes must not be used
to tune geometry thresholds: they prove a model-health blast radius, not the
quality of the intended deterministic-plus-Gemma recovery path.

## Additional findings

### P1 — Detector capability is misrepresented

All 65 cases reported `detector_asset_state=PLACEHOLDER` and
`ASSET_VALIDATION_FAILED`. Runtime logs reported that contour detection was not
available and OCR-only fallback was used. The packaged detector files are tiny
placeholder artifacts while their manifest does not honestly declare stub
mode. This is a release/capability issue, not a reason to add screenshot-specific
geometry rules.

### P1 — The deterministic fast path is useful but incomplete

D005 completed layout in about two seconds without layout Gemma. It retained
four candidates, proved three clean boundaries, ran crop OCR on three, and
validated one. This confirms that deterministic proposal and ownership logic
must remain the fast path.

For most other screenshots, ownership remained unproven. Across the full run,
32 full-image sentinels were safely prevented from becoming ownership proof.
Common terminal reasons included ambiguous boundaries, peer overlap, and
partial or incomplete regions. Those gates correctly prevented unsafe writes.

For the 41 oracle-joined cases, the reference contains 36 expected extractable
surfaces. A bounded diagnostic found a non-sentinel candidate with IoU at least
0.75 for only 16 of 36 surfaces. IoU is not ownership proof. The only trusted
oracle-joined candidate was the negative control, and none of the 41 became
validated. Consequently, the handful of visually clean archived crops is
diagnostic evidence, not corpus success.

D003 also proved that rough Gemma layout recovery exists: Gemma returned two
rough seeds, but deterministic refinement rejected both. Refinement failures
need typed, topology-level analysis after the Gemma-health rerun.

### P1 — Clean-crop field extraction is still weak

Only seven crops reached field extraction. Two were non-coupon false-positive
crops and one was an incomplete control/code/redeem band. Four were clean coupon
surfaces. Of those four, one validated, two ended
`OFFER_CODE_ROLE_INSEPARABLE`, and one ended
`VLM_CROP_LAYOUT_UNRESOLVED`.

The source contains two general problems:

1. A valid, disjoint Gemma mapping to candidate-local OCR span IDs cannot
   replace contaminated deterministic offer guesses when every earlier offer
   proposal contained the exact code. That blocks the recovery path intended
   to separate offer and code roles.
2. Field verification collapses model abstention, partial layout, and positive
   multi-card contamination into the same unresolved contradiction. These must
   remain unsafe for automatic saving, but they require different review and
   recovery outcomes.

Exact values must continue to come only from candidate-crop OCR. Gemma may map
semantic roles to stable OCR span IDs; it may not emit authoritative codes,
dates, amounts, store names, or offers.

### P2 — Difficult-case latency is too high

All-case latency was approximately 10.1 seconds at p50, 131.6 seconds at p95,
and 159.6 seconds maximum. The median is misleading because 58 later cases did
not run Gemma. For D001 through D007, median latency was approximately 132
seconds. Full-image Gemma layout took about 64–98 seconds, and successful long
field-Gemma calls took about 54–57 seconds.

Correctness and failure isolation must be fixed before performance is tuned.
Ownership gates must not be weakened to reduce latency.

## Expiry contract

The corpus is test evidence only and must not change expiry behavior. Preserve
exactly these rules:

1. If crop OCR contains an absolute expiry date, use it.
2. If crop OCR contains expiry in days, calculate from a reliable screenshot
   metadata date.
3. Otherwise leave expiry absent/unknown.

Do not calculate relative hours, invent dates, accept an exact VLM date, or add
merchant-specific logic.

## Scalable correction plan

### Phase 1 — Isolate Gemma request failures from runtime health

Add a typed failure policy at the Gemma runtime/control boundary:

- Request-local output failures: malformed framing, invalid JSON, truncation,
  output limit, and request context overflow. Fail the current request safely
  without changing a healthy runtime to `FAILED`.
- Recoverable engine failures: timeout, service death, lost engine state,
  cancellation caused by engine loss, and streaming unavailability. Move to
  `RECOVERY_REQUIRED`; permit exactly one serialized next-session health probe.
- Permanent failures: missing model, incompatible runtime/OpenCL, engine
  creation failure, or a genuine failed health probe.
- Unknown ordinary inference errors enter bounded recovery rather than
  permanently poisoning the runtime. Coalesce concurrent requests behind one
  serialized health probe; a successful probe keeps `READY`, while a failed
  probe may persist `FAILED`.

Never accept malformed output. Required sequence test:

```text
valid request
→ malformed response
→ current request routes to review
→ runtime remains READY
→ next session is admitted
```

### Phase 2 — Prove the failure sequence on the exact device build

Run D007 followed by D008 and D009. D007 may safely route to review after a
malformed response, but D008 and D009 must not receive `HEALTH_CHECK_FAILED`
solely because of D007. They must show model admission/start or a separately
proven bounded recovery probe. Coupon rows remain unchanged in review-only
mode.

### Phase 3 — Rerun the identical frozen corpus

Build and install one exact task artifact, then rerun the same 65 SHA-pinned
images with the same model, mode, and no user intervention. Require a typed
terminal result for every requested Gemma stage. Keep automatic writes at zero.

Only this healthy rerun can establish genuine geometry failure clusters.

### Phase 4 — Make detector capability truthful

Treat detector availability as an independent task. Either package and validate
a real generic detector with detector-specific tests, or explicitly report the
proposal source as unavailable. Do not compensate for placeholder assets with
screenshot-specific thresholds. Geometry recall cannot be accepted while the
advertised proposal source is a placeholder.

### Phase 5 — Correct repeated geometry failures only

Retain the universal architecture:

```text
deterministic proposals
→ deterministic ownership when sufficient
→ one full-image Gemma recovery when unresolved
→ Gemma rough regions as search seeds only
→ deterministic boundary refinement
→ contamination and ownership validation
```

Persist proposal counts, fusion results, raw/parsed/refined Gemma region counts,
and typed refinement rejection reasons. Select corrections only from repeated
topology clusters. Never use merchant identity, observed coupon text, or fixed
sample coordinates as routing logic.

Judge structural acceptance on the 41 SHA-pinned oracle cases. Require the
negative control to produce zero trusted coupon surfaces, all 36 expected
surfaces to be isolated within documented coordinate tolerance, partial
neighbors to remain exclusion zones, and cross-card ownership errors/writes to
remain zero. Report the other 24 cases separately as exploratory safety data.

### Phase 6 — Separate field roles from crop-layout trust

Field Gemma receives a clean validated crop plus stable OCR span IDs and returns
only role/state classifications. Distinguish:

- positive multi-card contamination;
- positive partial/incomplete crop;
- layout abstention/low confidence;
- semantic field-role mapping.

Contamination and incompleteness stay review-only. Abstention may block
automatic saving but must not erase valid crop OCR evidence or invalidate an
independently proven boundary.

### Phase 7 — Repair offer/code arbitration

Allow a valid disjoint mapping of OFFER and CODE to candidate-local OCR span IDs
to supersede contaminated deterministic offer proposals. Reject unknown IDs,
cross-candidate IDs, overlap, code-bearing offer spans, or unsupported OCR.
Review-only mode and all boundary/bundle gates remain unchanged.

### Phase 8 — Prove reviewed saving, then optimize

After the full review-only rerun is accurate, explicitly open one validated
candidate, review it, and save it. Prove exactly one Coupon row, candidate
`COMMITTED` state, linked coupon ID, typed user evidence, and idempotent repeat.
Unresolved and contaminated candidates must still create zero Coupon rows.

Then measure engine preparation, queue wait, admitted inference, parsing,
refinement, crop OCR, and field labeling separately. Preserve the deterministic
fast path, use one layout recovery per session revision, cache by source/crop and
schema/model identity, and avoid unnecessary field-Gemma calls.

## Acceptance gates

- One malformed response disabling later sessions: 0.
- Review-only Coupon writes: 0.
- Full-image sentinel ownership: 0.
- Partial candidate saves: 0.
- Cross-card committed fields: 0.
- Model-originated exact fields: 0.
- Duplicate candidate commits: 0.
- 65/65 fresh correlated terminal outcomes.
- 41/41 SHA-matched reference cases receive structural verdicts.
- Unknown expiry remains absent; no date invention.
- Full Java 17 unit tests, debug assembly, invariant checks, and
  `git diff --check` pass.
- The exact frozen corpus passes again on the physical device.

## Evidence and restoration

Primary sealed evidence root (local machine):

```text
/private/tmp/coupon-phone-corpus-evidence-chain-6WtLK6xJ
```

Important artifact hashes:

- Segment 1 tar:
  `328fe284c19bf267a3b29985f627d98e32bd236c6f197e5c0a9d49d2c3923061`
- Segment 2 tar:
  `0dc78cdc29b3d1b4680202d985b4e80f72a09c732c4df6c003f255d06ed2ec7d`
- Evaluation app-state tar:
  `e2070932041ad4f0fc0013476c9d7e079591dcdf2cfcc43f426eed80c57e689c`
- Sanitized JSON outcomes:
  `0c696ea5ed9b5ce3ea0f6f9bbc88a9c2dcbc1d6b99ff8989ad15ff012d77ce64`
- Sanitized CSV outcomes:
  `2466976286131aaba7e0ceae2a60678c2a449ecad00e11690b5e6139d551455e`
- SHA-only oracle join:
  `2e73de39e7e0b6a5c4a0fe012338581dbaaed5ed03ff84195fb17474141d473e`

After evaluation, the pre-test app data was restored without replacing Gemma
or Tesseract. Room table counts, WorkManager state, protected preference/model
hashes, 74 external app-file hashes, and the Home-screen text manifest matched
the stopped baseline. The app is currently on that restored baseline.

## Delivery status

### Implementation update

The confirmed source corrections were subsequently implemented and reviewed
through the repository Planner/Developer/Tester workflow:

- Request-local Gemma output failures no longer mutate global runtime health.
- Engine uncertainty uses one serialized recovery probe; success/failure health
  settlement occurs before the next gateway admission.
- Generic `unsupported` text no longer proves permanent runtime incompatibility.
- Placeholder detector assets are explicitly declared unavailable.
- Multi-card contamination, partial crops, and model layout abstention have
  distinct review outcomes.
- Valid disjoint candidate-local OCR span roles can repair contaminated
  deterministic offer/code guesses without giving Gemma exact-text authority.

Verification passed with Java 17:

- Focused Gemma runtime/admission tests.
- Focused detector, crop visual-state, and field-role tests.
- Full `:app:testDebugUnitTest`.
- `:app:assembleDebug`.
- Candidate-pipeline invariant checker.
- `git diff --check`.

Built universal debug APK SHA-256:

```text
a10288dac889d45ab3dd97251408eda0f070638ae61f59b68e32d85f54112406
```

Physical-device acceptance was not run after this implementation because no
device was visible to ADB at the verification boundary. D007→D008→D009, the
healthy 41-case oracle rerun, and explicit reviewed-save proof therefore remain
`NOT RUN`. Geometry was intentionally not tuned, and automatic-save gates
remain closed.

The shared worktree currently has extensive overlapping changes. A task-owned
commit is blocked until the tree is frozen and the Phase 1 hunks can be proven
separable without staging unrelated work.

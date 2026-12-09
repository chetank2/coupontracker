# Phone Corpus Production-Pipeline Report

Date: 2026-08-25  
Status: `PARTIAL` diagnostic evidence; not release acceptance  
Scope: Frozen 65-image corpus on the connected Moto g82 5G, through the installed production `ACTION_SEND` and candidate-first pipeline

## Tested identity

- Branch/HEAD at run preparation: `feature/qwen-multi-coupon-extraction` at `616b9407be99d71829240a190031d459d08a1fd9`.
- Tested worktree identity: `b5096ad4578148f9088b373852b477a74cd5ddfbfb1e72ade1b266f37b06649a`.
- Installed APK: `app-arm64-v8a-debug-v1.1.29.apk`.
- Installed APK SHA-256: `a10288dac889d45ab3dd97251408eda0f070638ae61f59b68e32d85f54112406`.
- Installed model: the already-installed Gemma model was retained rather than replaced. Its exact file hashes and model/preferences identity are frozen in `baseline/model-preferences-sha256.txt` under each evidence segment.
- Configured and effective pipeline mode: `AUTHORITATIVE_REVIEW_ONLY`.
- Pipeline version observed in sessions: `candidate-v3`.
- Corpus: 65 SHA-frozen images copied from the host corpus; source and device-input manifests were captured.

This was a dirty-worktree test. The installed APK and tested-tree patch were frozen, but the result is not exact-commit release proof. No automatic-save gate was opened.

## Completion accounting

- All 65 inputs were dispatched across the two completed run segments.
- 64 inputs have durable per-case reports: D001-D025 and D027-D065.
- The live runner observed D026 (`Screenshot_20250502-200616.png`) in `AWAITING_LAYOUT` beyond the 900-second case deadline. That observation was not retained in a durable final case snapshot, so it must not be presented as durable status proof or counted as terminal, review-required, or proven zero-write.
- The 64 durable cases all ended as `REVIEW_REQUIRED`.
- The 64 durable cases produced zero Coupon-row deltas.
- No case proved an end-to-end reviewed Coupon save because review interaction was outside this run's authorization.

## Aggregate outcome for the 64 durable reports

| Measure | Result |
| --- | ---: |
| Durable reports | 64 |
| Session status `REVIEW_REQUIRED` | 64 |
| Coupon-row delta | 0 |
| Candidate rows | 95 |
| Candidate `REVIEW_REQUIRED` | 89 |
| Candidate `VALIDATED` | 2 |
| Candidate `PARTIAL_ONLY` | 3 |
| Candidate `REJECTED` | 1 |
| Session last stage `CANDIDATE_REVIEW_READY` | 29 |
| Session last stage `LAYOUT_UNRESOLVED` | 35 |
| Global OCR cases | 64 |
| Crop OCR cases | 29 |
| Gemma layout allowed | 63 |
| Gemma layout success | 28 |
| Gemma layout timeout | 20 |
| Gemma layout malformed | 5 |
| Gemma layout empty | 8 |
| Gemma layout failed | 2 |
| Gemma field success | 36 |
| Gemma field malformed | 2 |
| Gemma health denied | 0 |

Candidate terminal/review reasons across the 95 candidates:

| Reason | Count |
| --- | ---: |
| `VLM_CROP_LAYOUT_ABSTAINED` | 34 |
| `FULL_IMAGE_SENTINEL_NOT_OWNERSHIP_ELIGIBLE` | 31 |
| `BOUNDARY_OR_OWNERSHIP_AMBIGUOUS` | 10 |
| `INCOMPLETE_REGION_UNRESOLVED` | 5 |
| `PEER_BOUNDARY_OVERLAP` | 5 |
| `INCOMPLETE_REGION` | 3 |
| `AWAITING_USER_CONFIRMATION` | 2 |
| `OFFER_CODE_ROLE_INSEPARABLE` | 2 |
| `VLM_MALFORMED_RESPONSE:ROOT_KEYS_MISMATCH` | 2 |
| `NESTED_PANEL_NOT_OWNERSHIP_ELIGIBLE` | 1 |

## D027-D065 continuation segment

The corrected continuation harness produced 39 durable terminal reports:

| Measure | Result |
| --- | ---: |
| Cases | 39 |
| Terminal sessions | 39 |
| `REVIEW_REQUIRED` sessions | 39 |
| Coupon-row delta | 0 |
| Candidates | 65 |
| Field-evidence rows | 382 |
| Global OCR spans | 2,994 |
| Gemma layout requested/started | 39 / 39 |
| Gemma health denied | 0 |
| Median harness elapsed time | 137,722 ms |
| 95th-percentile harness elapsed time | 385,278 ms |
| Maximum harness elapsed time | 892,125 ms |

The 892-second harness maximum must not be presented as pure app inference time. D060's app session settled in roughly 153 seconds; the remaining delay was ADB/harness polling stall. App-stage latency and harness wall time must be reported separately.

## Proven issues, ordered by first loss

### 1. Measured coupon boundaries are still the dominant failure

Thirty-one candidates ended as ownership-ineligible full-image sentinels and ten as boundary/ownership ambiguous. The detector frequently failed to produce a usable measured coupon surface, particularly on list, partial-card, modal, and complex-background layouts. Gemma often received only an inadequate proposal set and could not recover a missing boundary.

Against the tracked numeric boundary oracles for 22 reported coupon cases:

- only 8 produced any measured proposal;
- only 6 produced any validated proposal;
- 14 produced no measured candidate;
- 5 reached best complete-card IoU of at least 0.90;
- 7 reached IoU of at least 0.75;
- 15 were below 0.50, including the 14 no-measured-candidate cases.

Examples include D013 selecting a top partial card instead of the complete card, D014 producing an over-broad surface, D019 finding a near-exact surface but classifying it incomplete, and D048/D049 producing inconsistent peer handling in repeated grids.

### 2. Gemma layout reliability and liveness are not production-ready

Layout inference had 20 timeouts, 5 malformed results, 8 empty results, and 2 failures across the durable set. The live runner observed D026 nonterminal beyond 900 seconds, but did not retain that state durably. Gemma health admission itself was not denied, so the main problem is request liveness/output reliability rather than the model simply being absent.

D007, D016, D024, and D025 ran inside a long shared sequence and may have been affected by preceding request state or sequence pressure. Their failures are real observations but are contaminated for deterministic per-image diagnosis; they require isolated reruns before assigning a stable image-specific root cause.

### Isolated follow-up results

A later contained follow-up ran these cases from force-stopped, fresh processing state. D016, D024, and D025 each started from the same raw/byte-backed `READY` Gemma-health baseline. All three were admitted with zero Gemma queue wait and then restored the exact pre-case private bytes, logical database dump, raw shared preferences/model state, and external Coupons manifest before the next case was allowed to start.

| Case | Isolated terminal result | Gemma layout result | Candidate result | Coupon delta | Restoration |
| --- | --- | --- | --- | ---: | --- |
| D016 | `REVIEW_REQUIRED / LAYOUT_UNRESOLVED` in 230,701 ms | Native generation completed, then `MALFORMED / VLM_MALFORMED_RESPONSE` at 136,670 ms | Unvalidated full-image sentinel | 0 | Private, logical DB, protected/raw prefs, external exact |
| D024 | `REVIEW_REQUIRED / LAYOUT_UNRESOLVED` in 235,628 ms | `TIMEOUT / VLM_TIMEOUT` at 150,099 ms | Unvalidated full-image sentinel | 0 | Private, logical DB, protected/raw prefs, external exact |
| D025 | `REVIEW_REQUIRED / LAYOUT_UNRESOLVED` in 231,739 ms | `TIMEOUT / VLM_TIMEOUT` at 150,129 ms | Unvalidated full-image sentinel | 0 | Private, logical DB, protected/raw prefs, external exact |

This changes the interpretation of the original sequence results:

- D024 and D025 timeouts reproduce without queueing behind another coupon, so they are single-request layout liveness failures rather than corpus queue poisoning.
- D016 no longer times out in isolation, but its completed JSON fails the layout contract. Its underlying problem is output/schema reliability, not a usable recovered boundary.
- D007 independently reproduced `VLM_INFERENCE_FAILED:GemmaVisionGenerationException` after 124,096 ms and settled safely with zero writes. Its logical databases and external corpus restored exactly, but the first isolated harness did not back up `shared_prefs/gemma_vision_runtime_health.xml`; only that runtime-health timestamp changed. Because the pre-D007 raw XML was not preserved anywhere, it was not synthesized or overwritten. D007 telemetry restoration is therefore explicitly not exact and one strict-contained rerun remains pending if exact restoration proof is required.

### 3. Clean crop field verification rejects too much useful OCR evidence

Crop OCR ran for 29 cases, while 34 candidates ended with `VLM_CROP_LAYOUT_ABSTAINED`. Device evidence showed crops where OCR contained plausible store, code, offer, or relative-expiry spans, but field Gemma abstained, returned unknown/low-confidence states, or contradicted the OCR-owned role. D020 and D023 are representative: measured crops and useful OCR evidence existed, but the candidate still could not reach a reviewable accepted field bundle.

The safe exact-text authority remained with OCR, which is correct. The missing capability is reliable semantic role selection over candidate-local OCR span IDs without allowing Gemma to invent exact values.

### 4. Multi-candidate latency is too high

Crop OCR commonly completed in a fraction of a second, while field Gemma frequently took about 50 seconds per candidate. Multi-card cases such as D049 and D063 serialized several field calls and took multiple minutes. Per-candidate progress, bounded admitted-inference timing, result reuse, and avoiding unnecessary field-model calls remain required.

### 5. Negative/non-coupon rejection is insufficient

D001 and D002 are non-coupon Google Forms images. D001 still produced a measured, boundary-validated coupon-like surface before the field validator safely routed it to review. Zero-write safety worked, but proposal/type rejection is not sufficiently precise.

### 6. Repeated grids and partial-card layouts remain inconsistent

D005 found four rectangles but validated only one. D048 found eight candidate regions with no validated candidate despite reasonable overlap with expected cards. D049 found seven candidates, including several strong regions, but produced a mixture of abstentions, malformed field output, and incomplete regions. D003 detected only a partial candidate despite a complete card being visible between partial neighbors.

### 7. Review-only behavior prevents proof that saving works

Two candidates reached `VALIDATED`/`AWAITING_USER_CONFIRMATION`, but the run intentionally did not perform user review. Therefore, zero saved Coupons is expected in the installed mode and is not by itself a commit-path failure. It does mean the complete user journey—review, save, linked candidate, idempotency, and Home card rendering—remains unproven.

### 8. Warm share intake is not proven

Exploratory evidence showed that a warm `ACTION_SEND` using normal flags did not create a new intake/session, while the corpus harness used a `CLEAR_TOP` route to continue collection. This is useful first-loss evidence but not a controlled acceptance test. The run does not prove that ordinary warm share works and does not authorize claiming that `CLEAR_TOP` represents normal user behavior.

### 9. Restoration byte identity is incomplete and logical identity is unproven

Post-run restoration was exact for protected model/preferences state and `/storage/emulated/0/Coupons`. Private byte comparison differed in six unique volatile SQLite/WAL/SHM paths involving the Coupon database, WorkManager, and Android DataTransport.

The harness captured the private byte baseline before force-stop but made the restorable backup after force-stop. SQLite checkpointing can therefore explain the byte mismatch. However, no pre-run deterministic logical database dump was captured, and the device disconnected before a post-restore semantic comparison could be completed. The correct conclusion is:

- private byte drift is confirmed in the six unique volatile database paths;
- logical database/work-state drift is not proven;
- exact logical restoration is also not proven.

All 64 durable reports show zero Coupon deltas, and protected/external manifests are exact, but those facts cannot substitute for a before/after logical database comparison.

## Safety conclusions

The installed review-only gates prevented unsafe Coupon writes across all 64 durable reports. Full-image sentinels, ambiguous/partial regions, peer overlap, malformed model responses, crop abstention, and inseparable field roles all settled without a Coupon-row delta. This is meaningful safety evidence.

It is not extraction-success evidence. The corpus found no automatically saved coupon, no manually reviewed saved coupon, only two candidates awaiting confirmation, and widespread layout/field abstention. The current build is safer than an unsafe fallback, but it is not production-complete for successful extraction.

## Controlled device-closure results

### Standard cold-to-warm share

A separately baselined test used ordinary Android flags `0x10000001` and no `CLEAR_TOP`:

- Cold D005 returned Android `LaunchState: COLD` and created exactly one SHA-correlated session, which reached `REVIEW_REQUIRED / CANDIDATE_REVIEW_READY`.
- Warm D063 returned Android `Status: ok` and `LaunchState: HOT`, but created no D063 SHA-correlated session after more than 60 seconds. The database still contained only the D005 session.
- Because intake should be immediate, the run stopped rather than waiting 900 seconds for extraction that had never been scheduled.
- Recovery then matched the force-stopped phase baseline exactly for private bytes, deterministic logical database dump, complete raw shared preferences/model state, and external Coupons media.

This confirms the exploratory lead as a production defect: Android delivers the warm share to the existing activity/task, but the app does not create a new intake/session.

### Real reviewed-save journey

A second separately baselined D005 run dynamically discovered one candidate persisted as `VALIDATED`, `bundleValidationDecision=ACCEPT`, and `AWAITING_USER_CONFIRMATION`. Accessibility-derived navigation opened the actual queue, candidate review list, and Check coupon form. No candidate ID, extracted value, or tap coordinate was fixed in advance.

Observed UI behavior:

- The review list displayed the validated crop and its extracted store, offer, code, and expiry. The list rendered the expiry as raw epoch milliseconds, which is a user-facing formatting defect.
- The Check coupon form displayed populated store, description, redeem code, and a formatted expiry date.
- Activating the accessibility-matched `Save coupon` control once produced the form error `Expiry can only be saved when it is supported by this coupon crop.`
- The candidate remained unsaved and the Coupon delta was zero.

This is a candidate/commit authority contradiction: candidate bundle validation authorizes user confirmation and presents an expiry, while reviewed-save validation rejects that same candidate's expiry authority. No Coupon linkage, duplicate/idempotency behavior, or Home-card rendering could be reached. The test did not remove or edit the expiry to force a write, and D063 fallback was not used because D005 did produce an eligible candidate.

The recovery trap restored the phase, and fresh force-stopped comparison was exact for private bytes, logical databases, complete raw preferences/model state, and external media.

## Evidence integrity correction

The original isolated evidence checksum included a self-referential checksum file and a D025 polling SHM artifact that was still volatile. It is not a complete stable seal. A corrected stable seal excludes seal files themselves and poll-db WAL/SHM scratch companions while retaining terminal reports, durable JSON, logs, screenshots, baselines, logical dumps, and restoration diffs.

- Corrected isolated stable-seal SHA-256: `8a8fc69c50f0dc1c290a499d72d80d037f935b9a54543ae563a84763aecc66f4`.
- Device-closure stable-seal SHA-256: `28680675aacec65063128b2ad1719354082d38360e9de3cdaa340cfa42798e20`.

## Pending controlled proof — do not run without a new accepted packet

### A. Strict-contained D007 rerun only

D016, D024, and D025 now have isolated results with exact restoration. D007 has an isolated behavioral result, but its runtime-health telemetry was not exactly restored. If strict containment is required, rerun D007 once from the current explicit raw/byte-backed `READY` baseline. Force-stop before baseline; preserve the entire raw `shared_prefs` tree plus byte manifests and deterministic logical database dump before making the app-private backup; dispatch once; restore after force-stop; and require private, logical, protected/raw-preference, and external equality.

### B. Fix-and-retest closure defects

After separately planned production corrections, rerun the standard warm share and reviewed-save journeys. A reviewed save must add exactly one linked Coupon, retain candidate-scoped authority, remain idempotent, and render the Home card. No gate should open from the current failed closure evidence.

### C. Exact-commit verification

Any production fix must be committed as task-owned work and independently tested from the exact commit in a clean worktree. The current dirty-tree APK/evidence can guide root-cause planning but cannot open release gates.

## Evidence locations

- D001-D025 durable reports: `/private/tmp/coupon-65-run-60kQxa58/evidence`
- D026 source and interrupted segment evidence: `/private/tmp/coupon-65-run-60kQxa58/evidence`
- D027-D065 durable reports and aggregate: `/private/tmp/coupon-65-run-60kQxa58/evidence-D027-D065-attempt2`
- Discarded continuation harness attempt with no D027 session: `/private/tmp/coupon-65-run-60kQxa58/evidence-D027-D065-attempt1`
- Warm-share exploratory evidence: `/private/tmp/coupon-65-run-60kQxa58/warm-share-new-artifact`
- Artifact transition identity: `/private/tmp/coupon-65-run-60kQxa58/artifact-transition`
- Frozen source corpus: `/private/tmp/coupon-65-run-60kQxa58/source`
- First D007 isolated evidence, with non-exact runtime-health telemetry restoration: `/private/tmp/coupon-isolated-rerun-20260825`
- Corrected D016/D024/D025 isolated evidence with exact restoration: `/private/tmp/coupon-isolated-rerun-20260825-v2`
- Controlled warm-share and reviewed-save closure evidence: `/private/tmp/coupon-device-closure-20260825`

No production source, expected result, fixture, prompt, model, or automatic-save policy was changed by this diagnostic work.

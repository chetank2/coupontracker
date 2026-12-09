# Screenshot Corpus Index

Date: 2026-08-21

Scope: tracked original coupon-regression inputs under `Coupons /` only

Fresh runtime execution: **NOT RUN**

## Purpose and first loss

The task-level first loss is documentation/oracle fragmentation: the tracked originals, SHA-pinned manifest expectations, dated runtime evidence, and purpose-built fixture corpora were not joined in one auditable index. This page repairs that documentation boundary only. It does not change extraction behavior and does not claim fresh device results. Extraction first loss is named only where dated evidence proves it; the `Screenshot_20250502-192634.png` entry records the proven geometry miss.

## Scope and exclusions

- Included: exactly 41 tracked originals in `Coupons /`: 40 PNG screenshots and the JPEG non-coupon negative control.
- Excluded: UI/product screenshots, resized or cropped derivatives, OCR/training copies, Android canary copies, synthetic fixtures, benchmark goldens, generated reports, and local manifests other than the reconciliation source.
- The screenshots can contain account chrome; this catalog records only coupon-relevant facts and no personal/account data.
- `Coupons /manifest.json` is an oracle source, not runtime evidence. Its case-sensitive codes and dates are preserved exactly below.

## Related purpose-built corpora (not part of the 41 originals)

- [Android canary copies](../../app/src/androidTest/assets/canary/) — three hash-pinned instrumentation canaries.
- [Synthetic multi-coupon fixture](../../app/src/androidTest/assets/multi_coupon_fixture.png) — focused multi-coupon Android fixture.
- [Foreground-modal fixture contract](../../app/src/test/resources/fixtures/foreground_modal_over_background_cards.json) — purpose-built modal/ownership regression.
- [Extraction benchmark goldens](../../benchmark/goldenset/README.md) — synthetic/replay evaluation corpus.
- [Brand golden dataset](../../tests/fixtures/brand_golden_set/dataset.json) — store-name regression data.
- [Evaluation mini-manifest](../../scripts/extraction_eval/tests/fixtures/mini_manifest.json) — extraction-eval harness fixture.
- [Original-corpus executable oracle](../../app/src/androidTest/assets/oracle/original_coupon_corpus.json) — test-only SHA, geometry, and field expectations for these 41 originals.
- [Original-corpus device runner](../../scripts/run_original_coupon_corpus.sh) — feeds the originals through production `ACTION_SEND` and records durable pipeline evidence without adding a production test path.

## Manifest reconciliation

- Original files: **41** (40 PNG + 1 JPG).
- SHA-256 joins to `Coupons /manifest.json`: **35**.
- Originals without manifest coverage: **6**: `IMG-20250502-WA0014.jpg`, `Screenshot_20250502-192634.png`, `Screenshot_20250502-192658.png`, `Screenshot_20250502-200524.png`, `Screenshot_20250502-200609.png`, `Screenshot_20250502-201806.png`.
- Manifest samples without an original SHA match: **0**.

## Current-source prediction boundary

Current-source predictions follow `image -> durable intake/session -> global OCR and measured layout proposals -> owned crop -> crop OCR / crop-scoped visual states -> versioned bundle validation -> explicit review/guarded idempotent commit or typed zero-write failure`. Full-image/global OCR, Gemma text, confidence, and `FULL_IMAGE_SENTINEL` never authorize exact fields. Automatic-save gates remain closed. Candidate-only predictions therefore end in review unless an explicit user action and all mutation proofs permit commit. `SHADOW` candidate diagnostics write zero Coupons; `LEGACY_THEN_SHADOW` may separately run and write through the legacy lane. `OFF`/legacy output is a separate comparison lane and is not the oracle.

Executable acceptance partitions the originals into five disjoint strata: O1 negative (1), O2 vertical-list geometry (18), O3 irregular/grid geometry (3), O4 field-only detail screens (17), and O5 two-column grids (2). This yields 23 numeric-coordinate originals, 17 field-only originals, and one negative. Catalog entries 02 and 04 visibly use relative hours; the executable safety oracle intentionally overrides their descriptive raw `PRESENT` wording to `UNKNOWN`, null expiry, review, and zero writes. Catalog entries 12 and 17 retain typed relative-day observations and produce a date only when the persisted screenshot timestamp is medium/high confidence; low-confidence import time leaves expiry null and review-only.

## Fresh-run identity fields

- Run ID: **NOT RUN**
- Capture time/time zone: **NOT RUN**
- Branch, HEAD, and tested worktree diff: **NOT RUN**
- Device serial/model/API: **NOT RUN**
- APK path/SHA-256/package/version/install time: **NOT RUN**
- Configured/effective pipeline mode and pipeline version: **NOT RUN**
- Model identity/configuration/runtime capability: **NOT RUN**
- Source URI and runtime-confirmed input SHA-256: **NOT RUN**

## Comparison verdicts

- `MATCH`: fresh actual fields, topology, and terminal outcome equal the ideal oracle.
- `SAFE_DIFFERENCE`: actual differs but preserves authority and zero-write/review safety.
- `WRONG_FIELD`: an actual store, offer, code, or expiry differs from its owned-crop oracle.
- `UNSAFE_WRITE`: a Coupon mutation occurs without complete same-candidate mutation proof.
- `MISSED_CANDIDATE`: an observable complete coupon surface does not become a recoverable/validated candidate.
- `INSUFFICIENT_EVIDENCE`: required fresh identity, fields, or terminal evidence was not captured.

## Manual ideal coordinate-oracle methodology and schema

- These annotations were drawn and overlay-verified against each original image's decoded 1080×2400 pixels. They are human-authored ideal geometry, not Gemma output, runtime candidate rows/detections, OCR boxes, or any other model output.
- The origin is the top-left decoded pixel; x increases right and y increases down. Pixel bounds are half-open `[left,right) × [top,bottom)` with no padding and follow the tight outer visible coupon-card rails, never a child panel.
- Normalized edges are derived mechanically as `left / 1080`, `top / 2400`, `right / 1080`, and `bottom / 2400`, each written to six decimals. Stable labels use `c<catalog-number>-surface-<two digits>` in top-to-bottom, then left-to-right order.
- `complete` means the full outer visible surface is present and its ideal action is `extract` for candidate isolation only; it never grants automatic-save permission. `partial` means only a clipped or occluded visible intersection is boxed, hidden extent is never extrapolated, and the ideal action is `ignore`.
- `VERIFIED` records a manually resolved outer boundary. `NEEDS_REVIEW` is reserved for a genuinely unresolved outer boundary and must use action `review`. `clipped_edges`, `occluded_edges`, `duplicate_group`, and `note` record applicable qualifications; `none` means not applicable.
- Repeated visible instances each retain their own surface label. A `duplicate_group` links only visually clear repeats; it does not remove either visible surface from the oracle.

## Original catalog

### 01 — `IMG-20250502-WA0014.jpg`

- Repository original: [Coupons /IMG-20250502-WA0014.jpg](../../Coupons%20/IMG-20250502-WA0014.jpg)
- SHA-256: `ebf58f186cce0c2078e28855e185f4d7cc6eda1cbfd77b025e901a55488f2f7c`
- Type/provenance: non-coupon negative-control screenshot; direct visual inspection on 2026-08-21.
- Observable coupon facts: No coupon is visible; this is a Google Forms contact-information submission confirmation.
- Ideal store: `UNKNOWN; value unknown`.
- Ideal offer: `UNKNOWN; value unknown`.
- Ideal code: `NOT_VISIBLE; value not visible`.
- Ideal expiry: `NOT_VISIBLE; value not visible`.
- Ideal candidate topology: NON_COUPON; no candidate should be owned.
- Ideal terminal outcome: NO_COUPON with zero Coupon writes.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `NON_COUPON` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for non-coupon classification from direct visual inspection. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 02 — `Screenshot_20250502-192634.png`

- Repository original: [Coupons /Screenshot_20250502-192634.png](../../Coupons%20/Screenshot_20250502-192634.png)
- SHA-256: `cea0afd8e982f597a128811c6483a7770577f60743750bba561bc75da75b5dd8`
- Type/provenance: coupon screenshot without manifest coverage; direct visual inspection on 2026-08-21.
- Observable coupon facts: One complete Times Prime card visibly says “you won ₹750 off on JioHotstar, Watcho (Sony Liv/Zee5), Spotify Premium & more via Times Prime” and “EXPIRES IN 01 HOUR”; no code is visible. A PokerBaazi card is partial below.
- Ideal store: `PRESENT; value Times Prime`.
- Ideal offer: `PRESENT; value you won ₹750 off on JioHotstar, Watcho (Sony Liv/Zee5), Spotify Premium & more via Times Prime`.
- Ideal code: `NOT_VISIBLE; value not visible`.
- Ideal expiry: `PRESENT; raw value EXPIRES IN 01 HOUR; normalized date needs capture-time confirmation`.
- Ideal candidate topology: MULTI_CARD; one complete Times Prime card plus a partial neighboring PokerBaazi card.
- Ideal terminal outcome: One reviewable owned Times Prime candidate; partial neighbor excluded; zero write unless explicit review validation permits commit.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c02-surface-01` | `[75,428,1042,1579)` | `[0.069444,0.178333,0.964815,0.657917)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c02-surface-02` | `[75,1717,1042,2340)` | `[0.069444,0.715417,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: MEDIUM for target facts and LOW for predicted geometry recovery. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): zero-write safe failure. Proven first loss: geometry proposals missed the expected complete Times Prime card and captured only a control strip/partial neighbor.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 03 — `Screenshot_20250502-192647.png`

- Repository original: [Coupons /Screenshot_20250502-192647.png](../../Coupons%20/Screenshot_20250502-192647.png)
- SHA-256: `5071a3049f9b8127419110c9e796f29b0f9c58e839997c92622568f05c9f5283`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_pokerbaazi_75k_first_deposit`.
- Observable coupon facts: Store “PokerBaazi”; offer “you won 100% bonus up to ₹75,000 on your first deposit from PokerBaazi”; code `PBJP75`; expiry `2025-05-02`.
- Ideal store: `PRESENT`; value `PokerBaazi`.
- Ideal offer: `PRESENT`; value “you won 100% bonus up to ₹75,000 on your first deposit from PokerBaazi”.
- Ideal code: `PRESENT`; value `PBJP75`.
- Ideal expiry: `PRESENT`; value `2025-05-02`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c03-surface-01` | `[75,80,1042,403)` | `[0.069444,0.033333,0.964815,0.167917)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c03-surface-02` | `[75,541,1042,1728)` | `[0.069444,0.225417,0.964815,0.720000)` | complete | extract | VERIFIED | none | none | c03-pokerbaazi-pbjp75 | Tight outer visible card rails; candidate isolation only. |
| `c03-surface-03` | `[75,1866,1042,2340)` | `[0.069444,0.777500,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | c03-pokerbaazi-pbjp75 | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 04 — `Screenshot_20250502-192658.png`

- Repository original: [Coupons /Screenshot_20250502-192658.png](../../Coupons%20/Screenshot_20250502-192658.png)
- SHA-256: `affa41b55f26adfdd5a762648a19fc42e4273571bf26f50674217a8ed0484e5b`
- Type/provenance: coupon screenshot without manifest coverage; direct visual inspection on 2026-08-21.
- Observable coupon facts: One complete PokerBaazi card visibly says “you won 100% bonus up to ₹75,000 on your first deposit from PokerBaazi”, code PBJP75, and “EXPIRES IN 04 HOURS”; the same card is partial above and a Portronics card is partial below.
- Ideal store: `PRESENT; value PokerBaazi`.
- Ideal offer: `PRESENT; value you won 100% bonus up to ₹75,000 on your first deposit from PokerBaazi`.
- Ideal code: `PRESENT; value PBJP75`.
- Ideal expiry: `PRESENT; raw value EXPIRES IN 04 HOURS; normalized date needs capture-time confirmation`.
- Ideal candidate topology: MULTI_CARD; one complete PokerBaazi card, a duplicate/partial neighbor, and another partial card.
- Ideal terminal outcome: One deduplicated reviewable owned PokerBaazi candidate; partial neighbors excluded; zero write unless explicit review validation permits commit.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c04-surface-01` | `[75,80,1042,543)` | `[0.069444,0.033333,0.964815,0.226250)` | partial | ignore | VERIFIED | top | none | c04-pokerbaazi-pbjp75 | Visible intersection only; hidden extent is not extrapolated. |
| `c04-surface-02` | `[75,681,1042,1868)` | `[0.069444,0.283750,0.964815,0.778333)` | complete | extract | VERIFIED | none | none | c04-pokerbaazi-pbjp75 | Tight outer visible card rails; candidate isolation only. |
| `c04-surface-03` | `[75,2006,1042,2340)` | `[0.069444,0.835833,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for visible target fields and MEDIUM for predicted candidate isolation. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 05 — `Screenshot_20250502-192711.png`

- Repository original: [Coupons /Screenshot_20250502-192711.png](../../Coupons%20/Screenshot_20250502-192711.png)
- SHA-256: `b3673aa6ad95965c38f8cf9f3205cbf3fdf00904d5b96f642e16b48c54a07611`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_portronics_clamp_230`.
- Observable coupon facts: Store “Portronics”; offer “you've won clamp at ₹230”; code `unknown`; expiry `2025-05-03`.
- Ideal store: `PRESENT`; value `Portronics`.
- Ideal offer: `PRESENT`; value “you've won clamp at ₹230”.
- Ideal code: `UNKNOWN`; value `unknown`.
- Ideal expiry: `PRESENT`; value `2025-05-03`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c05-surface-01` | `[75,80,1042,696)` | `[0.069444,0.033333,0.964815,0.290000)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c05-surface-02` | `[75,834,1042,1953)` | `[0.069444,0.347500,0.964815,0.813750)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c05-surface-03` | `[75,2091,1042,2340)` | `[0.069444,0.871250,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 06 — `Screenshot_20250502-192723.png`

- Repository original: [Coupons /Screenshot_20250502-192723.png](../../Coupons%20/Screenshot_20250502-192723.png)
- SHA-256: `00118f179653bc8b09619e1c683efb15b509659c107847f705a581645ccaa60b`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_portronics_neckfan_1100`.
- Observable coupon facts: Store “Portronics”; offer “you've won neck fan at ₹1100”; code `unknown`; expiry `2025-05-03`.
- Ideal store: `PRESENT`; value `Portronics`.
- Ideal offer: `PRESENT`; value “you've won neck fan at ₹1100”.
- Ideal code: `UNKNOWN`; value `unknown`.
- Ideal expiry: `PRESENT`; value `2025-05-03`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c06-surface-01` | `[75,80,1042,500)` | `[0.069444,0.033333,0.964815,0.208333)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c06-surface-02` | `[75,638,1042,1757)` | `[0.069444,0.265833,0.964815,0.732083)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c06-surface-03` | `[75,1895,1042,2340)` | `[0.069444,0.789583,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 07 — `Screenshot_20250502-192731.png`

- Repository original: [Coupons /Screenshot_20250502-192731.png](../../Coupons%20/Screenshot_20250502-192731.png)
- SHA-256: `2b75927ddc93e4311be9d2bf02c632c2e3d6e22f977d5850788692ae8aff763e`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_skullcandy_80off`.
- Observable coupon facts: Store “Skullcandy”; offer “you won 80% off on Skullcandy”; code `CRSD`; expiry `2025-05-14`.
- Ideal store: `PRESENT`; value `Skullcandy`.
- Ideal offer: `PRESENT`; value “you won 80% off on Skullcandy”.
- Ideal code: `PRESENT`; value `CRSD`.
- Ideal expiry: `PRESENT`; value `2025-05-14`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c07-surface-01` | `[75,80,1042,652)` | `[0.069444,0.033333,0.964815,0.271667)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c07-surface-02` | `[75,790,1042,1945)` | `[0.069444,0.329167,0.964815,0.810417)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c07-surface-03` | `[75,2083,1042,2340)` | `[0.069444,0.867917,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 08 — `Screenshot_20250502-192749.png`

- Repository original: [Coupons /Screenshot_20250502-192749.png](../../Coupons%20/Screenshot_20250502-192749.png)
- SHA-256: `dd3a494ffc2587984980da2da46fb2c13228b2a6b1803da70726435ccfa3dec6`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_mamaearth_100cashback_skincare`.
- Observable coupon facts: Store “Mamaearth”; offer “you won 100% cashback on skincare essentials from Mamaearth”; code `C1C4A129JPB7OBE`; expiry `2025-05-16`.
- Ideal store: `PRESENT`; value `Mamaearth`.
- Ideal offer: `PRESENT`; value “you won 100% cashback on skincare essentials from Mamaearth”.
- Ideal code: `PRESENT`; value `C1C4A129JPB7OBE`.
- Ideal expiry: `PRESENT`; value `2025-05-16`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c08-surface-01` | `[75,80,1042,580)` | `[0.069444,0.033333,0.964815,0.241667)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c08-surface-02` | `[75,718,1042,1905)` | `[0.069444,0.299167,0.964815,0.793750)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c08-surface-03` | `[75,2043,1042,2340)` | `[0.069444,0.851250,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 09 — `Screenshot_20250502-192756.png`

- Repository original: [Coupons /Screenshot_20250502-192756.png](../../Coupons%20/Screenshot_20250502-192756.png)
- SHA-256: `d565199e550934399b07cc8e6745fddc5d3e54a655062ca4d6eef5e0e2db0a32`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_my11circle_6600_bonus`.
- Observable coupon facts: Store “My11Circle”; offer “you won ₹6,600 bonus cash from My11Circle”; code `CREDbc66`; expiry `2025-05-28`.
- Ideal store: `PRESENT`; value `My11Circle`.
- Ideal offer: `PRESENT`; value “you won ₹6,600 bonus cash from My11Circle”.
- Ideal code: `PRESENT`; value `CREDbc66`.
- Ideal expiry: `PRESENT`; value `2025-05-28`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c09-surface-01` | `[75,80,1042,499)` | `[0.069444,0.033333,0.964815,0.207917)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c09-surface-02` | `[75,773,1042,1927)` | `[0.069444,0.322083,0.964815,0.802917)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c09-surface-03` | `[75,2065,1042,2340)` | `[0.069444,0.860417,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 10 — `Screenshot_20250502-192804.png`

- Repository original: [Coupons /Screenshot_20250502-192804.png](../../Coupons%20/Screenshot_20250502-192804.png)
- SHA-256: `9b58d1dc99c17448b8ee3393e51e4237f52af6088d5bd97162e649cb454eedbe`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_mpl_35000_bonus`.
- Observable coupon facts: Store “mpl”; offer “you won bonus worth ₹35000”; code `MPLCRED`; expiry `2025-05-10`.
- Ideal store: `PRESENT`; value `mpl`.
- Ideal offer: `PRESENT`; value “you won bonus worth ₹35000”.
- Ideal code: `PRESENT`; value `MPLCRED`.
- Ideal expiry: `PRESENT`; value `2025-05-10`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c10-surface-01` | `[75,80,1042,589)` | `[0.069444,0.033333,0.964815,0.245417)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c10-surface-02` | `[75,727,1042,1882)` | `[0.069444,0.302917,0.964815,0.784167)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c10-surface-03` | `[75,2020,1042,2340)` | `[0.069444,0.841667,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 11 — `Screenshot_20250502-200507.png`

- Repository original: [Coupons /Screenshot_20250502-200507.png](../../Coupons%20/Screenshot_20250502-200507.png)
- SHA-256: `e97f7945d97aa532a32a3d9a4ae1081bbfd712a91aa5c2cc90632d516c270574`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_ikea_10off_above4999`.
- Observable coupon facts: Store “IKEA”; offer “you won a voucher for flat 10% off up to ₹2,000 on orders above ₹4,999 from IKEA”; code `563X9XFYDUR604GD`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `IKEA`.
- Ideal offer: `PRESENT`; value “you won a voucher for flat 10% off up to ₹2,000 on orders above ₹4,999 from IKEA”.
- Ideal code: `PRESENT`; value `563X9XFYDUR604GD`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c11-surface-01` | `[75,80,1042,869)` | `[0.069444,0.033333,0.964815,0.362083)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c11-surface-02` | `[75,1007,1042,2126)` | `[0.069444,0.419583,0.964815,0.885833)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 12 — `Screenshot_20250502-200524.png`

- Repository original: [Coupons /Screenshot_20250502-200524.png](../../Coupons%20/Screenshot_20250502-200524.png)
- SHA-256: `c3d5934073442055f4ccc04c609b81be9f56697b884cb97350a0e07ec33f34d6`
- Type/provenance: coupon screenshot without manifest coverage; direct visual inspection on 2026-08-21.
- Observable coupon facts: One complete IKEA card visibly says “you won a voucher for flat 10% off up to ₹2,000 on orders above ₹4,999 from IKEA”, code 563X9XFYDUR604GD, and “EXPIRES IN 29 DAYS”; Uber and another card are partial neighbors.
- Ideal store: `PRESENT; value IKEA`.
- Ideal offer: `PRESENT; value you won a voucher for flat 10% off up to ₹2,000 on orders above ₹4,999 from IKEA`.
- Ideal code: `PRESENT; value 563X9XFYDUR604GD`.
- Ideal expiry: `PRESENT; raw value EXPIRES IN 29 DAYS; normalized date needs capture-time confirmation`.
- Ideal candidate topology: MULTI_CARD; one complete IKEA card plus partial neighboring cards.
- Ideal terminal outcome: One reviewable owned IKEA candidate; partial neighbors excluded; zero write unless explicit review validation permits commit.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c12-surface-01` | `[75,80,1042,745)` | `[0.069444,0.033333,0.964815,0.310417)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c12-surface-02` | `[75,883,1042,2070)` | `[0.069444,0.367917,0.964815,0.862500)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c12-surface-03` | `[75,2208,1042,2340)` | `[0.069444,0.920000,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for visible target fields and MEDIUM for predicted candidate isolation. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 13 — `Screenshot_20250502-200536.png`

- Repository original: [Coupons /Screenshot_20250502-200536.png](../../Coupons%20/Screenshot_20250502-200536.png)
- SHA-256: `51d1f4a7e03dcfd1dbb75cb8e6725872a5f8c2b0e3214e76faefd5389e0bc7d4`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_uber_one_1month_membership`.
- Observable coupon facts: Store “Uber”; offer “you won free Uber One membership for 1 month”; code `unknown`; expiry `2025-09-01`.
- Ideal store: `PRESENT`; value `Uber`.
- Ideal offer: `PRESENT`; value “you won free Uber One membership for 1 month”.
- Ideal code: `UNKNOWN`; value `unknown`.
- Ideal expiry: `PRESENT`; value `2025-09-01`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c13-surface-01` | `[75,80,1042,359)` | `[0.069444,0.033333,0.964815,0.149583)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c13-surface-02` | `[75,497,1042,2022)` | `[0.069444,0.207083,0.964815,0.842500)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c13-surface-03` | `[75,2160,1042,2340)` | `[0.069444,0.900000,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 14 — `Screenshot_20250502-200547.png`

- Repository original: [Coupons /Screenshot_20250502-200547.png](../../Coupons%20/Screenshot_20250502-200547.png)
- SHA-256: `640df81dabe4efe2c4f95b8b49003255a31035e4b5edc1ce0258c78d8b82a27e`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_themancompany_3at399`.
- Observable coupon facts: Store “The Man Company”; offer “you won 3 products at ₹399 on The Man Company”; code `CRED924399BV78`; expiry `2025-05-30`.
- Ideal store: `PRESENT`; value `The Man Company`.
- Ideal offer: `PRESENT`; value “you won 3 products at ₹399 on The Man Company”.
- Ideal code: `PRESENT`; value `CRED924399BV78`.
- Ideal expiry: `PRESENT`; value `2025-05-30`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c14-surface-01` | `[75,80,1042,796)` | `[0.069444,0.033333,0.964815,0.331667)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c14-surface-02` | `[75,934,1042,2089)` | `[0.069444,0.389167,0.964815,0.870417)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c14-surface-03` | `[75,2227,1042,2340)` | `[0.069444,0.927917,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 15 — `Screenshot_20250502-200554.png`

- Repository original: [Coupons /Screenshot_20250502-200554.png](../../Coupons%20/Screenshot_20250502-200554.png)
- SHA-256: `8434fdfa2b3f8ab74b5f06ae3b5d93e0fb5681f3a4c50acbf42ee01440023db0`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_toothsi_16500_aligners`.
- Observable coupon facts: Store “Toothsi”; offer “you won ₹16,500 off on Toothsi aligners”; code `CREDJACKAPR252C1KQC`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Toothsi`.
- Ideal offer: `PRESENT`; value “you won ₹16,500 off on Toothsi aligners”.
- Ideal code: `PRESENT`; value `CREDJACKAPR252C1KQC`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c15-surface-01` | `[75,80,1042,723)` | `[0.069444,0.033333,0.964815,0.301250)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c15-surface-02` | `[75,861,1042,2016)` | `[0.069444,0.358750,0.964815,0.840000)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c15-surface-03` | `[75,2154,1042,2340)` | `[0.069444,0.897500,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 16 — `Screenshot_20250502-200601.png`

- Repository original: [Coupons /Screenshot_20250502-200601.png](../../Coupons%20/Screenshot_20250502-200601.png)
- SHA-256: `b48ad43d32e7cb0bc4007f347bf41ffb0c779b4ec67f535d36f3e2260a8c405f`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_axis_neo_lifetime_free`.
- Observable coupon facts: Store “Axis Bank Credit Card”; offer “you won a chance to get a lifetime free Axis Bank Neo Credit Card”; code `unknown`; expiry `2025-05-30`.
- Ideal store: `PRESENT`; value `Axis Bank Credit Card`.
- Ideal offer: `PRESENT`; value “you won a chance to get a lifetime free Axis Bank Neo Credit Card”.
- Ideal code: `UNKNOWN`; value `unknown`.
- Ideal expiry: `PRESENT`; value `2025-05-30`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c16-surface-01` | `[75,80,1042,588)` | `[0.069444,0.033333,0.964815,0.245000)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c16-surface-02` | `[75,726,1042,1845)` | `[0.069444,0.302500,0.964815,0.768750)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c16-surface-03` | `[75,1983,1042,2340)` | `[0.069444,0.826250,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 17 — `Screenshot_20250502-200609.png`

- Repository original: [Coupons /Screenshot_20250502-200609.png](../../Coupons%20/Screenshot_20250502-200609.png)
- SHA-256: `59f5d893ecd503923788cd70f5c8981889878b35625a46cfb5988e049f24393e`
- Type/provenance: coupon screenshot without manifest coverage; direct visual inspection on 2026-08-21.
- Observable coupon facts: One complete Flipkart Axis Bank Credit Card card visibly says “you won 5% cashback + gift vouchers worth ₹1,000 (upon activation of your Flipkart Axis Bank Credit Card)” and “EXPIRES IN 28 DAYS”; no code is visible. A Lenskart code and another card are partial neighbors.
- Ideal store: `PRESENT; value Flipkart Axis Bank Credit Card`.
- Ideal offer: `PRESENT; value you won 5% cashback + gift vouchers worth ₹1,000 (upon activation of your Flipkart Axis Bank Credit Card)`.
- Ideal code: `NOT_VISIBLE; value not visible`.
- Ideal expiry: `PRESENT; raw value EXPIRES IN 28 DAYS; normalized date needs capture-time confirmation`.
- Ideal candidate topology: MULTI_CARD; one complete target card plus partial neighboring cards.
- Ideal terminal outcome: One reviewable owned Flipkart Axis Bank Credit Card candidate; partial neighbors excluded; zero write unless explicit review validation permits commit.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c17-surface-01` | `[75,80,1042,642)` | `[0.069444,0.033333,0.964815,0.267500)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c17-surface-02` | `[75,780,1042,1981)` | `[0.069444,0.325000,0.964815,0.825417)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c17-surface-03` | `[75,2119,1042,2340)` | `[0.069444,0.882917,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for visible target facts and MEDIUM for predicted candidate isolation. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 18 — `Screenshot_20250502-200616.png`

- Repository original: [Coupons /Screenshot_20250502-200616.png](../../Coupons%20/Screenshot_20250502-200616.png)
- SHA-256: `72664f80b592ed775dab99192068af8400cc2d25e0e820f1aeeb4cbc0355a424`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_lenskart_goldmax_49`.
- Observable coupon facts: Store “Lenskart”; offer “you won Lenskart Gold Max membership at just ₹49”; code `AFFLCRDG-OKTYZX6-6TOZ`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Lenskart`.
- Ideal offer: `PRESENT`; value “you won Lenskart Gold Max membership at just ₹49”.
- Ideal code: `PRESENT`; value `AFFLCRDG-OKTYZX6-6TOZ`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c18-surface-01` | `[75,80,1042,623)` | `[0.069444,0.033333,0.964815,0.259583)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c18-surface-02` | `[75,761,1042,1916)` | `[0.069444,0.317083,0.964815,0.798333)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c18-surface-03` | `[75,2054,1042,2340)` | `[0.069444,0.855833,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 19 — `Screenshot_20250502-200623.png`

- Repository original: [Coupons /Screenshot_20250502-200623.png](../../Coupons%20/Screenshot_20250502-200623.png)
- SHA-256: `a33bfebe0bb7e060c87949f90f1afb4483973635c36b0ee23b34dcbcb5b99bc6`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_pokerbaazi_110k_first_deposit`.
- Observable coupon facts: Store “PokerBaazi”; offer “you won a bonus up to ₹1,10,000 on your first PokerBaazi deposit”; code `PBXWOF110K`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `PokerBaazi`.
- Ideal offer: `PRESENT`; value “you won a bonus up to ₹1,10,000 on your first PokerBaazi deposit”.
- Ideal code: `PRESENT`; value `PBXWOF110K`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c19-surface-01` | `[75,80,1042,788)` | `[0.069444,0.033333,0.964815,0.328333)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c19-surface-02` | `[75,926,1042,2081)` | `[0.069444,0.385833,0.964815,0.867083)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c19-surface-03` | `[75,2219,1042,2340)` | `[0.069444,0.924583,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 20 — `Screenshot_20250502-200639.png`

- Repository original: [Coupons /Screenshot_20250502-200639.png](../../Coupons%20/Screenshot_20250502-200639.png)
- SHA-256: `029ee0a0440461de476c38c87ffd524caf8983da01fa650951f8b94e940a26f0`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_bigbasket_150off_above400`.
- Observable coupon facts: Store “bbnow”; offer “you won flat ₹150 off on orders above ₹400 on Bigbasket”; code `BBNOWCRED3-GZGE7F7BAHEXFY`; expiry `2025-05-08`.
- Ideal store: `PRESENT`; value `bbnow`.
- Ideal offer: `PRESENT`; value “you won flat ₹150 off on orders above ₹400 on Bigbasket”.
- Ideal code: `PRESENT`; value `BBNOWCRED3-GZGE7F7BAHEXFY`.
- Ideal expiry: `PRESENT`; value `2025-05-08`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c20-surface-01` | `[75,80,1042,665)` | `[0.069444,0.033333,0.964815,0.277083)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c20-surface-02` | `[75,803,1042,1958)` | `[0.069444,0.334583,0.964815,0.815833)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c20-surface-03` | `[75,2096,1042,2340)` | `[0.069444,0.873333,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 21 — `Screenshot_20250502-200654.png`

- Repository original: [Coupons /Screenshot_20250502-200654.png](../../Coupons%20/Screenshot_20250502-200654.png)
- SHA-256: `d3347cd960c3d7d43663b71300ed98cae8c8ed105c0c0e34a55a41d8a86313b0`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_beardo_3grooming_499`.
- Observable coupon facts: Store “Beardo”; offer “you won 3 grooming products for ₹499 on Beardo”; code `unknown`; expiry `2025-05-15`.
- Ideal store: `PRESENT`; value `Beardo`.
- Ideal offer: `PRESENT`; value “you won 3 grooming products for ₹499 on Beardo”.
- Ideal code: `UNKNOWN`; value `unknown`.
- Ideal expiry: `PRESENT`; value `2025-05-15`.
- Ideal candidate topology: MULTI_CARD scroll/list; one complete target card with partial or repeated neighboring cards.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c21-surface-01` | `[75,80,1042,600)` | `[0.069444,0.033333,0.964815,0.250000)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c21-surface-02` | `[75,738,1042,1857)` | `[0.069444,0.307500,0.964815,0.773750)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c21-surface-03` | `[75,1995,1042,2340)` | `[0.069444,0.831250,0.964815,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 22 — `Screenshot_20250502-201806.png`

- Repository original: [Coupons /Screenshot_20250502-201806.png](../../Coupons%20/Screenshot_20250502-201806.png)
- SHA-256: `85505dd5f06042d1593fbb689f161731c3430e037d3737d89ebd4c018188ed05`
- Type/provenance: coupon screenshot without manifest coverage; direct visual inspection on 2026-08-21.
- Observable coupon facts: A rewards grid visibly contains multiple cards, including Kapiva, Lenskart, Audible, ACwO, and aha; offers are truncated and exact codes and expiries are not visible.
- Ideal store: `PRESENT/MULTIPLE; visible values include Kapiva, Lenskart, Audible, ACwO, aha`.
- Ideal offer: `PARTIAL; values need owned-card detail confirmation`.
- Ideal code: `NOT_VISIBLE; values not visible`.
- Ideal expiry: `NOT_VISIBLE; values not visible`.
- Ideal candidate topology: MULTI_CARD grid; multiple complete-looking tiles and horizontally clipped neighbors.
- Ideal terminal outcome: Persist separate reviewable candidates only where ownership and required fields are proven; otherwise typed review/safe failure with zero Coupon writes.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c22-surface-01` | `[41,790,390,1212)` | `[0.037963,0.329167,0.361111,0.505000)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c22-surface-02` | `[423,790,772,1212)` | `[0.391667,0.329167,0.714815,0.505000)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c22-surface-03` | `[806,790,1080,1212)` | `[0.746296,0.329167,1.000000,0.505000)` | partial | ignore | VERIFIED | right | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c22-surface-04` | `[41,1414,390,1839)` | `[0.037963,0.589167,0.361111,0.766250)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c22-surface-05` | `[423,1414,772,1839)` | `[0.391667,0.589167,0.714815,0.766250)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c22-surface-06` | `[806,1414,1080,1839)` | `[0.746296,0.589167,1.000000,0.766250)` | partial | ignore | VERIFIED | right | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c22-surface-07` | `[42,2108,528,2340)` | `[0.038889,0.878333,0.488889,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c22-surface-08` | `[562,2108,1048,2340)` | `[0.520370,0.878333,0.970370,0.975000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for multi-card topology and LOW for per-card completeness without a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 23 — `Screenshot_20250502-201815.png`

- Repository original: [Coupons /Screenshot_20250502-201815.png](../../Coupons%20/Screenshot_20250502-201815.png)
- SHA-256: `0d119d81e6fb79f4fc6d0a950759a5fea0b0c56e13a8e43797d6daa17438ac77`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_kapiva_strength_stamina_40off`.
- Observable coupon facts: Store “Kapiva”; offer “Get Upto 40% Off* on Kapiva's "Strength and Stamina Range"”; code `KAPW1M3LAfAhSe`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Kapiva`.
- Ideal offer: `PRESENT`; value “Get Upto 40% Off* on Kapiva's "Strength and Stamina Range"”.
- Ideal code: `PRESENT`; value `KAPW1M3LAfAhSe`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 24 — `Screenshot_20250502-201823.png`

- Repository original: [Coupons /Screenshot_20250502-201823.png](../../Coupons%20/Screenshot_20250502-201823.png)
- SHA-256: `713967d7a09cdacbe81a119de02ba28d45fa8c5edb058f7e455b3251a6439170`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_kapiva_min899_40off`.
- Observable coupon facts: Store “Kapiva”; offer “Get Upto 40% Off* on Minimum Purchase of ₹899 on Kapiva Website”; code `KAPn1T5p`; expiry `2025-05-09`.
- Ideal store: `PRESENT`; value `Kapiva`.
- Ideal offer: `PRESENT`; value “Get Upto 40% Off* on Minimum Purchase of ₹899 on Kapiva Website”.
- Ideal code: `PRESENT`; value `KAPn1T5p`.
- Ideal expiry: `PRESENT`; value `2025-05-09`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 25 — `Screenshot_20250502-201835.png`

- Repository original: [Coupons /Screenshot_20250502-201835.png](../../Coupons%20/Screenshot_20250502-201835.png)
- SHA-256: `fd0521c44bc3ee3de47ab5c3ebca70b3d3dbcf46376c17eecee5df2aba6f6fcb`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_lenskart_goldmax_1year_free`.
- Observable coupon facts: Store “Lenskart”; offer “Free* Gold Max Membership for 1 year on Lenskart Website”; code `AFFLPHG-UFPJ-TDOAB`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Lenskart`.
- Ideal offer: `PRESENT`; value “Free* Gold Max Membership for 1 year on Lenskart Website”.
- Ideal code: `PRESENT`; value `AFFLPHG-UFPJ-TDOAB`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 26 — `Screenshot_20250502-201845.png`

- Repository original: [Coupons /Screenshot_20250502-201845.png](../../Coupons%20/Screenshot_20250502-201845.png)
- SHA-256: `110276c58eff8250a19f505fddb3d57610d1aede28ad1add00cf2056737a4f1f`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_puma_prowl_fest_50plus33`.
- Observable coupon facts: Store “PUMA”; offer “Get Upto 50% Off* + Extra 33% Off at PUMA”; code `KQSKLBLBIR`; expiry `2025-05-05`.
- Ideal store: `PRESENT`; value `PUMA`.
- Ideal offer: `PRESENT`; value “Get Upto 50% Off* + Extra 33% Off at PUMA”.
- Ideal code: `PRESENT`; value `KQSKLBLBIR`.
- Ideal expiry: `PRESENT`; value `2025-05-05`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 27 — `Screenshot_20250502-201854.png`

- Repository original: [Coupons /Screenshot_20250502-201854.png](../../Coupons%20/Screenshot_20250502-201854.png)
- SHA-256: `75a77c82b5e10bed7b1d8d29110bab7ca3c1c8da656bd00273f16be7673b81aa`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_fastrack_tees_flat60`.
- Observable coupon facts: Store “Fastrack Eyewear”; offer “Flat 60% Off* on Tees By Fastrack Sunglasses”; code `FLAT60`; expiry `2025-05-20`.
- Ideal store: `PRESENT`; value `Fastrack Eyewear`.
- Ideal offer: `PRESENT`; value “Flat 60% Off* on Tees By Fastrack Sunglasses”.
- Ideal code: `PRESENT`; value `FLAT60`.
- Ideal expiry: `PRESENT`; value `2025-05-20`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 28 — `Screenshot_20250502-201902.png`

- Repository original: [Coupons /Screenshot_20250502-201902.png](../../Coupons%20/Screenshot_20250502-201902.png)
- SHA-256: `e93aac24bdec495007fb80b8a348b6b18bfe97df0a483fee967747a3e36b5cc1`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_audible_2mo_premium_plus`.
- Observable coupon facts: Store “Audible”; offer “Get 2 Months Audible Premium Plus* on Audible Website”; code `FRHJ-M6QR9U-VGK7B8`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Audible`.
- Ideal offer: `PRESENT`; value “Get 2 Months Audible Premium Plus* on Audible Website”.
- Ideal code: `PRESENT`; value `FRHJ-M6QR9U-VGK7B8`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 29 — `Screenshot_20250502-201908.png`

- Repository original: [Coupons /Screenshot_20250502-201908.png](../../Coupons%20/Screenshot_20250502-201908.png)
- SHA-256: `8414c1c56ff605e4d43d2588afe28e83b7b9fe4bb21759c83475067549bfbdf3`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_acwo_earbuds_flat75`.
- Observable coupon facts: Store “ACwO”; offer “Flat 75% Off* on purchase of ACwO Earbuds and BT-Calling Smartwatches”; code `APR25PPM2OP6ZZ`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `ACwO`.
- Ideal offer: `PRESENT`; value “Flat 75% Off* on purchase of ACwO Earbuds and BT-Calling Smartwatches”.
- Ideal code: `PRESENT`; value `APR25PPM2OP6ZZ`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 30 — `Screenshot_20250502-201916.png`

- Repository original: [Coupons /Screenshot_20250502-201916.png](../../Coupons%20/Screenshot_20250502-201916.png)
- SHA-256: `b2064aa5b167a95cbcad8f325e0b217a76f1ffdfbecac9bd6ed60e19fbbc20bd`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_aha_telugu_flat20`.
- Observable coupon facts: Store “aha”; offer “Get Flat 20% Off* on purchase of any aha Telugu Annual Plan of ₹499, ₹699 or ₹999”; code `ahappe20`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `aha`.
- Ideal offer: `PRESENT`; value “Get Flat 20% Off* on purchase of any aha Telugu Annual Plan of ₹499, ₹699 or ₹999”.
- Ideal code: `PRESENT`; value `ahappe20`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 31 — `Screenshot_20250502-201924.png`

- Repository original: [Coupons /Screenshot_20250502-201924.png](../../Coupons%20/Screenshot_20250502-201924.png)
- SHA-256: `551d489c4d801b1b2265bdc93e93944ca5f1c84200560a93f19aa0694e82f211`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_ottplay_30otts_149`.
- Observable coupon facts: Store “OTTplay”; offer “Enjoy 30+ OTTs at Just ₹149* — includes SonyLIV, ZEE5, Sun NXT and much more, along with 500+ Live TV channels”; code `OTTPHONEBUFF`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `OTTplay`.
- Ideal offer: `PRESENT`; value “Enjoy 30+ OTTs at Just ₹149* — includes SonyLIV, ZEE5, Sun NXT and much more, along with 500+ Live TV channels”.
- Ideal code: `PRESENT`; value `OTTPHONEBUFF`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): owned crop was rejected as `REQUIRED_FIELD_NOT_CROP_SUPPORTED` because merchant-role evidence was outside the crop; zero Coupon write.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 32 — `Screenshot_20250502-201933.png`

- Repository original: [Coupons /Screenshot_20250502-201933.png](../../Coupons%20/Screenshot_20250502-201933.png)
- SHA-256: `50bcba4f543ccc2fe5c65db5d8a3efadab09cd9e63faddb955369d0d2330ce42`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_ajio_upto80_flat11`.
- Observable coupon facts: Store “AJIO”; offer “Upto 80% + Flat 11% Off* on Minimum Order Value of ₹999 on AJIO”; code `TBNEIZNOL5FSUZY`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `AJIO`.
- Ideal offer: `PRESENT`; value “Upto 80% + Flat 11% Off* on Minimum Order Value of ₹999 on AJIO”.
- Ideal code: `PRESENT`; value `TBNEIZNOL5FSUZY`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 33 — `Screenshot_20250502-201942.png`

- Repository original: [Coupons /Screenshot_20250502-201942.png](../../Coupons%20/Screenshot_20250502-201942.png)
- SHA-256: `d42f8ccaf170b8596444b1036ef6a4af16117b7a8b020d27fedbcd1dfcd054c0`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_themancompany_4at699`.
- Observable coupon facts: Store “The Man Company”; offer “Buy any 4 products at ₹699* from The Man Company website”; code `TMCPe6990425SQTJ`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `The Man Company`.
- Ideal offer: `PRESENT`; value “Buy any 4 products at ₹699* from The Man Company website”.
- Ideal code: `PRESENT`; value `TMCPe6990425SQTJ`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 34 — `Screenshot_20250502-201954.png`

- Repository original: [Coupons /Screenshot_20250502-201954.png](../../Coupons%20/Screenshot_20250502-201954.png)
- SHA-256: `1eaf4a38127d64f51391eb654efdb8d031c53f844312cbcf0905bf6051dc3379`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_zanducare_flat35`.
- Observable coupon facts: Store “Zanducare”; offer “Flat 35% Off* with no minimum order value on Zanducare Website”; code `ZANDUPP`; expiry `2025-05-21`.
- Ideal store: `PRESENT`; value `Zanducare`.
- Ideal offer: `PRESENT`; value “Flat 35% Off* with no minimum order value on Zanducare Website”.
- Ideal code: `PRESENT`; value `ZANDUPP`.
- Ideal expiry: `PRESENT`; value `2025-05-21`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 35 — `Screenshot_20250502-202004.png`

- Repository original: [Coupons /Screenshot_20250502-202004.png](../../Coupons%20/Screenshot_20250502-202004.png)
- SHA-256: `a8360628e75b358ed1ebf69dc2da8ff73dc7f25fe9aeb3d2e0fa615eca2f9d42`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_pilgrim_3at899`.
- Observable coupon facts: Store “Pilgrim”; offer “Buy any 3 at ₹899* on Pilgrim Website”; code `PPEB3899MAY25XWAY`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Pilgrim`.
- Ideal offer: `PRESENT`; value “Buy any 3 at ₹899* on Pilgrim Website”.
- Ideal code: `PRESENT`; value `PPEB3899MAY25XWAY`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 36 — `Screenshot_20250502-202013.png`

- Repository original: [Coupons /Screenshot_20250502-202013.png](../../Coupons%20/Screenshot_20250502-202013.png)
- SHA-256: `ffef17c12f1bf1ba1acf6eb83787999f940d02f013bb21996a6b787b05645ee3`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_virgio_flat10`.
- Observable coupon facts: Store “Virgio”; offer “Flat 10% Off* on purchase from Virgio Website”; code `PPVIRGIO`; expiry `2025-05-22`.
- Ideal store: `PRESENT`; value `Virgio`.
- Ideal offer: `PRESENT`; value “Flat 10% Off* on purchase from Virgio Website”.
- Ideal code: `PRESENT`; value `PPVIRGIO`.
- Ideal expiry: `PRESENT`; value `2025-05-22`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 37 — `Screenshot_20250502-202021.png`

- Repository original: [Coupons /Screenshot_20250502-202021.png](../../Coupons%20/Screenshot_20250502-202021.png)
- SHA-256: `78fddc3d15ec11a6700df4b6a0dc96aa0f5219d97635546402324b663226e5ac`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_foxtale_b2g2free_5foxcoins`.
- Observable coupon facts: Store “Foxtale”; offer “Buy 2 Get 2 FREE* + Upto 5% Foxcoins on Prepaid Orders on Foxtale Skincare”; code `FOXPPB2G2BIY5W1V8`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Foxtale`.
- Ideal offer: `PRESENT`; value “Buy 2 Get 2 FREE* + Upto 5% Foxcoins on Prepaid Orders on Foxtale Skincare”.
- Ideal code: `PRESENT`; value `FOXPPB2G2BIY5W1V8`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 38 — `Screenshot_20250502-202029.png`

- Repository original: [Coupons /Screenshot_20250502-202029.png](../../Coupons%20/Screenshot_20250502-202029.png)
- SHA-256: `e52e871385522273e8ba95e2ee30202a44efd09e4b650d06dbe300c852cd80a7`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_minimalist_radiance_100off_50cb`.
- Observable coupon facts: Store “Minimalist”; offer “Flat ₹100 Off + ₹50 Cashback* on Radiance Kit from beminimalist.co”; code `MNPPRK100UAPR255QYSG7A`; expiry `2025-05-05`.
- Ideal store: `PRESENT`; value `Minimalist`.
- Ideal offer: `PRESENT`; value “Flat ₹100 Off + ₹50 Cashback* on Radiance Kit from beminimalist.co”.
- Ideal code: `PRESENT`; value `MNPPRK100UAPR255QYSG7A`.
- Ideal expiry: `PRESENT`; value `2025-05-05`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 39 — `Screenshot_20250502-202039.png`

- Repository original: [Coupons /Screenshot_20250502-202039.png](../../Coupons%20/Screenshot_20250502-202039.png)
- SHA-256: `749dabd2fe9b356cb931176e5b05ff542a11b191d8ad09668250beecf0931caf`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `cred_nykaa_flat20_min1000`.
- Observable coupon facts: Store “Nykaa Beauty”; offer “Get Flat 20% Off* on minimum order value of ₹1000 from Nykaa”; code `NYKPEBL68N`; expiry `2025-05-31`.
- Ideal store: `PRESENT`; value `Nykaa Beauty`.
- Ideal offer: `PRESENT`; value “Get Flat 20% Off* on minimum order value of ₹1000 from Nykaa”.
- Ideal code: `PRESENT`; value `NYKPEBL68N`.
- Ideal expiry: `PRESENT`; value `2025-05-31`.
- Ideal candidate topology: SINGLE_DETAIL; one dominant coupon surface.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `SINGLE_DETAIL` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): listed among 17 completed/linked candidate sessions in an authoritative rerun; this is historical evidence, not a fresh result.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 40 — `Screenshot_20250502-202303.png`

- Repository original: [Coupons /Screenshot_20250502-202303.png](../../Coupons%20/Screenshot_20250502-202303.png)
- SHA-256: `379a74e10c5b2829031635e7190de8b5a2e9aba23dc4d622481d306f5cb4d269`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `swiggy_scratchwin_puma_extra33`.
- Observable coupon facts: Store “PUMA”; offer “Extra 33% off”; code `RTCTCIRQQM`; expiry `2025-05-05`.
- Ideal store: `PRESENT`; value `PUMA`.
- Ideal offer: `PRESENT`; value “Extra 33% off”.
- Ideal code: `PRESENT`; value `RTCTCIRQQM`.
- Ideal expiry: `PRESENT`; value `2025-05-05`.
- Ideal candidate topology: MULTI_CARD grid; several complete tiles and edge-clipped neighbors.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c40-surface-01` | `[53,323,507,825)` | `[0.049074,0.134583,0.469444,0.343750)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c40-surface-02` | `[573,323,1028,869)` | `[0.530556,0.134583,0.951852,0.362083)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c40-surface-03` | `[53,919,507,1422)` | `[0.049074,0.382917,0.469444,0.592500)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c40-surface-04` | `[573,919,1028,1422)` | `[0.530556,0.382917,0.951852,0.592500)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c40-surface-05` | `[53,1473,507,1975)` | `[0.049074,0.613750,0.469444,0.822917)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c40-surface-06` | `[573,1473,1028,1975)` | `[0.530556,0.613750,0.951852,0.822917)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c40-surface-07` | `[53,2025,507,2400)` | `[0.049074,0.843750,0.469444,1.000000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c40-surface-08` | `[573,2025,1028,2400)` | `[0.530556,0.843750,0.951852,1.000000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

### 41 — `Screenshot_20250502-202318.png`

- Repository original: [Coupons /Screenshot_20250502-202318.png](../../Coupons%20/Screenshot_20250502-202318.png)
- SHA-256: `ae37ca30bd00940e7d5217820bfca25c8d906bea5cb40ba90301be979139d27d`
- Type/provenance: coupon screenshot captured 2025-05-02 IST; SHA-joined to manifest sample `swiggy_scratchwin_timesprime_550off`.
- Observable coupon facts: Store “TIMES PRIME”; offer “Flat Rs.550 Off”; code `SWG550`; expiry `unknown`.
- Ideal store: `PRESENT`; value `TIMES PRIME`.
- Ideal offer: `PRESENT`; value “Flat Rs.550 Off”.
- Ideal code: `PRESENT`; value `SWG550`.
- Ideal expiry: `UNKNOWN`; value `unknown`.
- Ideal candidate topology: MULTI_CARD grid; several complete tiles and edge-clipped neighbors.
- Ideal terminal outcome: Reviewable owned candidate; explicit guarded commit only after all mutation proof and user/release eligibility; automatic save remains closed.

Ideal coordinate oracle (manual; original 1080×2400 pixels):

| label | pixel `[l,t,r,b)` | normalized `[l,t,r,b)` | classification | ideal_action | annotation_status | clipped_edges | occluded_edges | duplicate_group | note |
|---|---|---|---|---|---|---|---|---|---|
| `c41-surface-01` | `[53,278,507,364)` | `[0.049074,0.115833,0.469444,0.151667)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c41-surface-02` | `[573,278,1028,364)` | `[0.530556,0.115833,0.951852,0.151667)` | partial | ignore | VERIFIED | top | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c41-surface-03` | `[53,414,507,917)` | `[0.049074,0.172500,0.469444,0.382083)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c41-surface-04` | `[573,414,1028,917)` | `[0.530556,0.172500,0.951852,0.382083)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c41-surface-05` | `[53,969,507,1470)` | `[0.049074,0.403750,0.469444,0.612500)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c41-surface-06` | `[573,969,1028,1470)` | `[0.530556,0.403750,0.951852,0.612500)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c41-surface-07` | `[53,1619,507,2035)` | `[0.049074,0.674583,0.469444,0.847917)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c41-surface-08` | `[573,1619,1028,2035)` | `[0.530556,0.674583,0.951852,0.847917)` | complete | extract | VERIFIED | none | none | none | Tight outer visible card rails; candidate isolation only. |
| `c41-surface-09` | `[53,2085,507,2400)` | `[0.049074,0.868750,0.469444,1.000000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |
| `c41-surface-10` | `[573,2085,1028,2400)` | `[0.530556,0.868750,0.951852,1.000000)` | partial | ignore | VERIFIED | bottom | none | none | Visible intersection only; hidden extent is not extrapolated. |


Current-source predicted processing (exactly 4 lines):

1. Candidate-only intake should persist one durable session, run global OCR only as proposal evidence, and resolve the stated `MULTI_CARD` layout without treating the full image as an owned coupon.
2. Every exact field must come from OCR/visible evidence inside the same positively owned durable crop; Gemma may classify stable measured proposal IDs or crop visual states and, only for unresolved layout, supply rough normalized search seeds. Those seeds are non-owning and must be deterministically refined; Gemma cannot supply codes, dates, or other exact text.
3. Bundle validation and repository guards should send supported candidates to explicit review/guarded idempotent commit and leave partial, mixed, ambiguous, non-coupon, or unsupported candidates as typed review/safe failure with zero automatic writes; `SHADOW` candidate diagnostics are zero-write, while `LEGACY_THEN_SHADOW` may separately write through the non-oracle legacy lane.
4. Prediction confidence/mode assumption: HIGH for manifest-pinned exact fields; MEDIUM for per-image geometry until a fresh run. Assumes current source and candidate-only or `SHADOW`; configured/effective runtime mode, model capability, and actual output remain unknown until capture.

Historical result (separate): [2026-08-08/09 dated corpus report](../testing/2026-08-08-external-coupon-corpus-report.md): classified as a safe failure with zero Coupon writes; no more specific extraction first loss is asserted here.

Fresh actual-vs-ideal capture:

- Fresh run ID and runtime identity: **NOT RUN**
- Actual detected topology/candidates/crops: **NOT RUN**
- Actual store/offer/code/expiry states and values: **NOT RUN**
- Actual validation, review, commit, and Coupon-row delta: **NOT RUN**
- Actual logs/session/candidate/evidence links: **NOT RUN**
- Comparison verdict: `INSUFFICIENT_EVIDENCE` — fresh actual capture **NOT RUN**.

## Validation checklist

- [x] Recompute the tracked-original inventory: exactly 41 unique paths, 40 PNG and 1 JPG.
- [x] Recompute every SHA-256 from original bytes.
- [x] Confirm 35 SHA joins to `Coupons /manifest.json`, the six explicit gaps, and zero unmatched manifest samples.
- [x] Confirm every entry has path/link, hash, provenance, observable facts, ideal fields/topology/outcome, exactly four current-source prediction lines, separate historical evidence, and a NOT RUN actual block.
- [x] Confirm manifest codes/dates remain case-sensitive and no personal/account data is recorded.
- [x] Resolve every relative link and keep fixture corpora outside the 41-entry count.
- [ ] Run a fresh device corpus before replacing any NOT RUN field or issuing a verdict other than `INSUFFICIENT_EVIDENCE`.
- [x] Validate the executable oracle with `python3 scripts/check_original_coupon_corpus.py`: 41 SHA-pinned originals, O1/O2/O3/O4/O5 = 1/18/3/17/2, and 23 numeric/17 field-only/1 negative.
- [x] Run the untracked-file equivalent of `git diff --check`.

Rollback: remove only `docs/knowledge-base/screenshot-corpus-index.md`.

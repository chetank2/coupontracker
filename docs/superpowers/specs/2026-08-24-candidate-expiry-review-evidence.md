# Candidate expiry review evidence

Owner: CouponTracker orchestrator  
Date: 2026-08-24  
Revision: 3

## Product Intake

Product Intake provenance: accepted orchestrator packet backed by Moto G82
session `b4a34cdd` and its durable session, candidate, evidence, and zero-write
rows.

User problem: a complete, user-confirmed coupon crop reached valid crop OCR and
field Gemma, but an unsupported relative-hours expiry caused the worker to
persist only diagnostic raw OCR. The resulting review had no supported fields
or useful draft even though those fields had valid candidate-owned evidence.

User-visible outcome: the unresolved expiry remains blank and clearly requires
review, while the same candidate's supported store, offer, crop OCR, and visual
code state remain available in a selectable review draft. Nothing is saved
automatically.

Primary user/workflow: a user uploads a screenshot, confirms a coupon crop, and
reviews the extracted draft when one field cannot be resolved safely.

Severity or business value: HIGH. The current path fails safely with zero
writes, but discards valid recovery evidence and prevents the user from
finishing a correctly isolated coupon.

User story: as a coupon holder, I can review the supported fields from my
confirmed crop even when an hours-based expiry cannot be converted under the
app's accepted expiry rules.

## Scope

In scope:

- retain supported crop evidence and visual evidence through normal worker
  settlement when expiry resolution returns a typed review reason;
- persist one non-accepted expiry evidence row with that typed reason and
  candidate-owned OCR span IDs;
- keep the draft expiry date null;
- preserve an accepted VLM `CODE=NOT_VISIBLE` state in review presentation;
- keep a successful crop-level visual verification independent from a
  field-level expiry authority review reason;
- route `AUTHORITATIVE_REVIEW_ONLY` to selectable review with zero automatic
  Coupon writes; and
- focused tests and postmortem evidence.

Non-goals:

- calculating relative hours or changing absolute/relative-days expiry rules;
- changing geometry, crop ownership, OCR, Gemma prompts/runtime, schemas,
  database migrations, worker architecture, retry/timeouts, or automatic-save
  gates;
- accepting exact values from VLM, rejected evidence, or full-image OCR;
- broad worker or presentation refactoring; and
- staging, committing, publication, PR, merge, or branch cleanup.

Impacted surfaces: candidate crop evidence construction, candidate worker
settlement, and durable review presentation.

UX states: supported fields render in an editable candidate draft; expiry is
`UNKNOWN` with no date; accepted VLM `CODE=NOT_VISIBLE` remains distinct from
OCR absence; unsafe or rejected evidence never authorizes a value/state.

Data or architecture impact: additive evidence behavior only. Existing Room
types are reused. Mutation authority, transactional commit, rollout gates, and
zero-write review behavior remain unchanged.

Evidence/analytics needed: persisted candidate status, field-evidence source/
status/reason/span IDs, selected Coupon link/count, and review presentation.
Do not record OCR text or model output in telemetry.

## Acceptance

Acceptance criteria:

1. Unsupported relative-hours expiry yields no accepted expiry evidence and no
   date, but one rejected OCR expiry row records `RELATIVE_HOURS_UNSUPPORTED`
   with owned crop span IDs.
2. Relative-days expiry with an unreliable source timestamp follows the same
   evidence path with `RELATIVE_EXPIRY_TIMESTAMP_WEAK`; it is not converted to
   a date.
3. When primary OCR misses expiry and the bounded alternate pass discovers
   either typed diagnostic, the rejected expiry references alternate crop span
   IDs without rejecting independently successful visual evidence.
4. Accepted store, offer, raw crop OCR, and VLM visual-state evidence survive
   the same worker run.
5. The candidate and session settle `REVIEW_REQUIRED`; the candidate is
   selectable from durable review state.
6. Accepted VLM `CODE=NOT_VISIBLE` is presented as `NOT_VISIBLE`. OCR-sourced or
   rejected `NOT_VISIBLE` evidence remains `UNKNOWN`.
7. `AUTHORITATIVE_REVIEW_ONLY` produces zero Coupon inserts and never invokes
   candidate commit.
8. Existing absolute-date and reliable relative-days behavior is unchanged.
9. Focused tests, Java 17 full unit tests, debug assembly, candidate invariants,
   and `git diff --check` pass; physical-device replay remains separate Tester
   evidence.

Acceptance tests: focused evidence construction, worker persistence/settlement/
zero-write, and review-presentation authority tests; full repository checks;
then exact-APK Moto replay of the same recovery workflow.

Risk class: HIGH.

Risk rationale: the change affects extraction evidence retained for user review
and therefore must preserve exact-text authority and all persistence guards,
even though automatic saving stays disabled.

Release target: local debug APK for independent Tester and Moto verification.

Rollout or release plan: retain `AUTHORITATIVE_REVIEW_ONLY`; do not open single
or multi automatic-save gates. Promote only after exact-APK device evidence.

Rollback or containment: remove the expiry-review evidence parameter/branch,
restore the isolated worker review return, and remove the presentation
`NOT_VISIBLE` branch in a separately reviewed change. Until then the change is
contained to the local dirty checkout and closed auto-save mode.

## Delivery Ledger

Persisted spec path and revision:
`docs/superpowers/specs/2026-08-24-candidate-expiry-review-evidence.md`, revision
3.

Repository and remote: `/Users/C/Documents/coupontracker-qwen`; remote not
queried.  
Starting branch and exact base SHA:
`feature/qwen-multi-coupon-extraction` at
`616b9407be99d71829240a190031d459d08a1fd9`.  
Working branch and target base branch: current local branch; no publication
target selected.  
Publication requested: NO.  
Publication authorization: NOT REQUESTED.  
PR, CI, reviewers, code owners, merge method, and post-merge plan: out of scope.  
Merge authorization: NOT REQUESTED.  
Branch cleanup: PRESERVE unless separately authorized.

Open questions: physical-device evidence must confirm the draft and explicit
review-save path after the exact APK is installed.

Bounded assumptions for non-material gaps: the current configured/effective
mode remains `AUTHORITATIVE_REVIEW_ONLY` for replay; if runtime mode differs,
Tester must stop rather than infer equivalent zero-write behavior.

Materially missing intake that blocks work: none for local implementation and
source/build verification. Exact-device acceptance remains pending.

# Production Pipeline Execution Remediation

Date: 2026-08-13

## Canonical problem

The dirty candidate-first tree has the correct ownership architecture, but
source acceptance, layout snapshot persistence, stage claims, terminal commits,
intake routing, and OCR/Gemma observability are not yet atomic or single-owner.
Static green tests therefore do not prove that an installed app will avoid
duplicate work, stranded sessions, false terminal state, lost transient input,
or unobservable model failure under process death and WorkManager redelivery.

Severity definitions:

- **S0**: wrong, duplicate, or unrecoverable Coupon persistence.
- **S1**: hang, stranded work, duplicate execution, misrouting, or false stage.
- **S2**: operability, diagnosis, or recovery weakness.
- **S3**: hardening that reduces future architectural drift.

## Audit issue matrix

Finding state is exclusive: **CONFIRMED** means the read-only source trace shows
the first-loss path; **UNPROVEN_RISK** means the invariant is required but the
trace did not demonstrate an executable loss. A risk is not promoted to
confirmed by intuition or by a missing test.

| ID | Severity | State | Phase | Evidence / first-loss pointer | Required acceptance proof |
|---|---:|---|---:|---|---|
| F01 Terminal commit CAS | S0 | CONFIRMED | 1 | Commit/finalizer paths can independently observe eligible non-terminal state before Coupon linkage. | Concurrent/replayed commits produce one Coupon link and one terminal transition. |
| F02 Transaction revalidation | S0 | CONFIRMED | 1 | Commit transaction lacks one session-active/revision CAS plus complete in-transaction ownership and eligibility revalidation. | Transaction re-reads active session/revision, candidate, evidence, eligibility, crop, and idempotency before one CAS write. |
| F03 Atomic layout children/evidence/session | S0 | CONFIRMED | 2 | Candidate, boundary evidence, crop, counts, and session-stage persistence are separate writes. | Crash injection cannot expose candidates without matching boundary evidence and snapshot state. |
| F04 Candidate existence falsely means layout complete | S1 | CONFIRMED | 2 | Resume/layout checks use persisted candidate existence without a committed snapshot proof. | Partial persistence resumes/replaces the snapshot; existence alone never finalizes layout. |
| F05 Typed claim outcomes | S1 | CONFIRMED | 1 | Worker claim APIs collapse ownership/contention/state into ambiguous scalar results. | Claims return acquired, live-busy, stale-recovered, terminal, or invalid-state. |
| F06 Durable attempts | S1 | CONFIRMED | 1 | Retry ceilings depend on delivery/runtime counters rather than a durable stage attempt. | Attempts survive death and enforce the configured ceiling independently of WorkManager counters. |
| F07 Durable source before `ACCEPTED` | S1 | CONFIRMED | 2 | Intake can persist an external/transient URI and accept before owned copy/hash completion. | Immediate provider revocation after `start` cannot break an accepted session. |
| F08 Unique verification chain | S1 | CONFIRMED | 1 | Resume/enqueue paths can create overlapping verification work identities for one revision/candidate. | Duplicate enqueue/resume executes one durable candidate stage and no duplicate model pass. |
| F09 Single boxed OCR pass | S1 | CONFIRMED | 3 | Proposal/extraction paths invoke OCR through separate unboxed calls without one persisted attempt outcome. | One bounded OCR attempt/result is shared by its stage consumers and always settles. |
| F10 Typed Gemma outcomes | S2 | CONFIRMED | 3 | Logs/control flow conflate skipped, unavailable, failed, malformed, and successful-empty. | Every Gemma decision emits a distinct typed diagnostic event. |
| F11 Independent geometry | S0 | UNPROVEN_RISK | 3 | Policy requires measured geometry, but the trace did not prove a current exact-field commit from agreement-only bounds. | Ownership proof rejects OCR/VLM agreement without independent measured geometry. |
| F12 Smart Capture convergence | S1 | CONFIRMED | 4 | Smart Capture retains a distinct intake/extraction handoff from gallery. | Same image creates the same durable request/session contract across both routes. |
| F13 All intake convergence | S1 | CONFIRMED | 4 | Capture, upload, share, batch, and PDF adapters retain separate orchestration branches. | Every adapter calls one intake router and contains no extraction fork. |
| F14 Single-owner intent routing | S1 | CONFIRMED | 4 | Activity and navigation layers can both interpret/consume incoming intents. | Cold/warm intent produces one durable event, one processing request, and one navigation. |
| F15 Per-item MIME/PDF | S1 | CONFIRMED | 4 | Multi-share classification derives behavior at intent level rather than for each URI/page. | Every URI is classified independently and every PDF page is rendered first. |
| F16 Durable batch event | S1 | CONFIRMED | 4 | Batch navigation/handoff depends on ephemeral preference/timing state. | A committed event survives death and is consumed once for the same batch. |
| F17 Review/crop link settlement | S0 | UNPROVEN_RISK | 5 | Multiple rows must settle together, but the trace did not demonstrate an inconsistent committed Coupon. | Save/reject/crop replacement atomically settles graph, counts, and Coupon link. |
| F18 Source vs crop presentation | S2 | CONFIRMED | 5 | Presentation fallback can expose the source artifact where an owned crop is expected. | UI types source diagnostics separately and never labels source as a saveable crop. |
| F19 Deadline/lease race | S1 | CONFIRMED | 5 | Source trace shows deadline settlement and worker terminal mutation as independent transitions without shared claim CAS. | Deadline cannot fail live work; expired claims reconcile without late mutation. |
| F20 Legacy status adapter | S2 | CONFIRMED | 5 | Legacy and candidate status vocabularies meet without one explicit compatibility boundary. | Legacy-only states enter candidate UI/state machines only through a tested adapter. |
| F21 Secure preferences recovery | S2 | UNPROVEN_RISK | 6 | Startup reads secure preferences without a demonstrated corrupt-store failure fixture. | Corruption recovers to observable, gates-closed defaults without losing Coupon data. |
| F22 Startup isolation | S1 | CONFIRMED | 6 | Broad startup exception scope can couple optional initialization to unrelated setup. | Foundational failures surface; optional jobs fail independently with typed health. |

## Non-negotiable authority invariants

- A multi-surface/full-image source cannot mutate exact Coupon fields.
- Exact store, offer, code, date, and amount values require candidate-crop OCR
  evidence; VLM cannot inject unsupported exact text.
- VLM may classify visual structure, ownership, foreground state, and grounded
  absence only.
- A candidate cannot commit before active-revision ownership, accepted typed
  boundary evidence, crop identity, field provenance, and bundle validation are
  revalidated in the commit transaction.
- Partial, mixed, ambiguous, stale, superseded, or full-image-sentinel candidates
  perform zero Coupon writes.
- WorkManager delivery is at-least-once; durable database claims and idempotency,
  not unique-work naming alone, own correctness.
- Every external source is copied and hashed before the session becomes
  `ACCEPTED`.
- One intent, batch event, session stage, layout revision, and candidate commit
  has exactly one control-plane owner.
- Auto-save gates remain closed throughout remediation and device acceptance.

## Implementation phases

### Phase 0 — Evidence freeze

Before behavioral changes, capture the dirty-tree diff, commit base, schema 21,
current APK identity, configured/effective rollout mode, existing session rows,
WorkManager state, log vocabulary, and the supplied screenshot corpus. Define a
single run ID that joins intake, stage leases, OCR, Gemma, candidate, commit, and
UI evidence. Preserve failing fixtures and logs without rewriting expectations.

### Phase 1 — Atomic commit and durable stage ownership

Add one additive Room migration `21 -> 22` with
the required `coupon_processing_stage_leases` and
`coupon_processing_stage_events` tables. A lease row contains a non-null stage
scope key, session ID, optional candidate ID, layout revision, stage,
owner/work ID, typed state, attempt count, lease timestamps, last outcome, and
failure code. A unique `(scopeKey, layoutRevision, stage)` index prevents two
owners for one stage identity.

Replace ambiguous integer stage claims with typed outcomes: `ACQUIRED`,
`BUSY_LIVE_LEASE`, `RECOVERED_STALE_LEASE`, `TERMINAL`, and `INVALID_STATE`.
Persist attempts before expensive execution and enforce bounded retries from
Room state. Rework verification scheduling so a revision has one durable lane
and each candidate stage is enqueued/executed once even after resume.

Strengthen `CommitProcessingCandidateUseCase`: in one transaction, re-read the
active session revision, candidate, accepted boundary/field evidence, crop
identity, bundle decision, and idempotency key; acquire terminal commit CAS;
write/merge the Coupon; link it; and update candidate/session terminal counts.
Late workers must observe terminal state and no-op.

Likely contracts/files include `CouponDatabase`, processing DAOs/entities,
`CandidateWorkerExecutionPolicy`, `ProcessingWorkIdentity`, candidate workers,
`CandidateSessionFinalizer`, and `CommitProcessingCandidateUseCase`.

### Phase 2 — Durable source and atomic layout snapshot

Move source copying, orientation normalization, hashing, dimensions, and
timestamp evidence ahead of `ACCEPTED`. `CouponProcessingCoordinator.start`
returns only after the durable source record exists; model/OCR work remains
asynchronous. Failed persistence creates a typed failed intake, never an
accepted dangling URI.

Persist a complete layout revision transactionally: candidates, typed boundary
evidence, crop artifact identities, proposal diagnostics, session counts, and
next-stage state commit together. Snapshot completion uses the existing typed
session `lastCompletedStage`, written in that same transaction only after
integrity counts match the inserted candidate/evidence/crop rows. No new
layout-complete column is required. Resume consumes a revision only when both
the typed stage and integrity counts prove completeness; otherwise it safely
replaces the incomplete revision and never skips missing evidence/crops.

Likely files include `RoomCouponProcessingCoordinator`, source-artifact helper,
`CandidatePipelineWorker`, `LayoutResolutionWorker`, session/candidate DAOs, and
crop persistence contracts.

### Phase 3 — Boxed OCR, typed Gemma outcomes, independent geometry

Run global OCR once per source revision behind a bounded, cancellation-safe
contract. Accepted global OCR evidence remains in the existing global OCR span
table; accepted crop evidence remains in the existing candidate/crop span and
field-evidence tables. The matching `coupon_processing_stage_events` row is the
exact typed location for engine identity, attempt number, outcome, timestamps,
latency, and failure code. Proposal/extraction consumers may read spans only
when that attempt event is `SUCCESS_WITH_RESULT`. Crop OCR likewise has one
bounded pass per candidate attempt. Circuit breakers and timeouts settle the
lease and event rather than leaving execution live.

Make Gemma outcomes explicit: `DISABLED`, `UNAVAILABLE`, `POLICY_SKIPPED`,
`NOT_NEEDED`, `TIMEOUT`, `CANCELLED`, `MALFORMED`, `FAILED`,
`SUCCESS_EMPTY`, and `SUCCESS_WITH_RESULT`. Persist latency, model identity,
input artifact identity, and outcome in `coupon_processing_stage_events`.
Gemma event rows are diagnostic proof only: they cannot advance session or
candidate state, authorize ownership, or authorize a Coupon write. State
transitions remain owned by the layout/verification transaction after it
validates measured proposals and accepted evidence. Do not treat
successful-empty as a runtime failure or skipped as attempted execution.

Require independent measured geometry for ownership. OCR anchors and Gemma may
rank or classify fixed proposed surfaces but cannot create ownership by agreeing
with each other. Keep full-image proposals non-owning and preserve partial
surfaces as exclusion zones.

Likely files include OCR coordinator/engines, candidate proposal engine,
geometry/composition policies, Gemma adapters/runtimes, layout and verification
workers, and evidence entities.

### Phase 4 — Unified intake, router, MIME, and durable batch

Create one application-level intake router used by gallery, scanner, Smart
Capture, Smart/Unified camera, single/multiple shares, batch, and rendered PDF
pages. Adapters only persist/canonicalize their source and submit a typed
request; they contain no extraction or rollout branch.

Make intent routing single-owner. Activity code converts an intent into one
durable pending-intake event; navigation consumes that event once. Deep links
and shared media are mutually resolved. Classify MIME per URI through
`ContentResolver`; render PDFs before creating image sessions, including mixed
multi-share input.

Replace preference timing handoffs with a durable batch event and one session
per source. Navigate only after the event transaction commits; restore and
consume it idempotently after process death. The fresh Phase 4 Planner packet
must decide, before schema 22 is frozen, whether the existing session model can
represent this without overloaded diagnostic fields. If not, that packet must
name the minimal batch-event table/columns/indexes and include them in
`MIGRATION_21_22`; if yes, it must name the exact existing typed owner. There is
no optional or runtime-conditional schema path.

Likely files include `MainActivity`, `AppNavigation`, `CouponInputManager`, all
capture/upload ViewModels and screens, `PendingSharedImageStore`, batch selection
and orchestration classes, and the intake router/coordinator.

### Phase 5 — Review settlement, presentation, deadline, legacy compatibility

Make review accept/reject and user-crop supersession transactionally settle the
active candidate graph and session counts. A crop child cannot leave its parent
or prior child active, and a reviewed Coupon link cannot coexist with an
unsettled candidate.

Split source-image diagnostics from owned-crop presentation types. The UI must
never substitute the full source where a crop is required or imply that a
diagnostic region is saveable.

Coordinate deadline and lease ownership: a deadline first checks live leases;
it may fail only abandoned/expired work through CAS. Late workers cannot write
after deadline settlement. Apply this to every authoritative mode.

Add an explicit legacy session/status adapter. Legacy rows remain readable and
unchanged, but `RUNNING`/`EXTRACTED` and legacy routing cannot leak into typed
candidate state machines or Home candidate queues.

### Phase 6 — Secure preferences and startup containment

Recover corrupt/unavailable secure preferences to safe, gates-closed defaults
with a typed health event. Do not erase user Coupon data or silently enable a
model/write path.

Keep foundational startup outside broad exception swallowing. Isolate optional
notification, telemetry, retraining, device-tier, and model-policy setup so one
optional failure cannot skip unrelated initialization. WorkManager/Hilt/database
failures are fatal and observable; optional failures are contained and recorded.

## Migration contract

- Database version becomes 22 through an additive `MIGRATION_21_22`.
- Add required `coupon_processing_stage_leases` with indexes for unique stage
  scope/revision/stage, session/revision, candidate, state, and lease expiry.
- Add required `coupon_processing_stage_events` with: event ID, non-null scope
  key, session ID, optional candidate ID, layout revision, stage, attempt,
  engine/model identity, typed outcome, input artifact identity, start/end time,
  latency, and failure code. Index session/revision/stage, candidate/stage, and
  `(scopeKey, layoutRevision, stage, attempt)`. Keep one terminal event per
  attempt. Retain events while their session is active/reviewable and thereafter
  for the configured diagnostic retention period; the slice Planner must test
  pruning and may propose 30 days as the initial default.
- Layout completion requires no new column: existing typed
  `lastCompletedStage` plus transaction integrity counts is authoritative.
- The Phase 4 Planner packet must resolve batch persistence before schema 22 is
  frozen. It either names an existing typed owner or includes one minimal
  batch-event table in this migration; it cannot leave the production schema
  conditional.
- Export and check in schema `22.json`.
- Test migrations from versions 19, 20, and 21 to 22, preserving every Coupon
  and legacy review/session row.
- Never attempt a Room downgrade during rollback.

## Execution-budget configuration

Timeouts, lease age, retry ceilings, and retention are named configuration
constants, not literals distributed through workers. Every slice Planner must
select and test its exact values against the real stage latency and cancellation
contract. Initial proposals—not silent changes—are a 10-minute lease (matching
the currently observed policy), three durable attempts, and 30-day completed
diagnostic-event retention. A slice may change a proposal only with focused
timeout, stale-recovery, and process-death evidence in its acceptance packet.

## Verification

### Unit tests

- Typed claim outcomes, stale lease recovery, durable attempt ceilings, and
  terminal commit CAS under concurrency.
- Transaction revalidation for stale revisions, superseded candidates, missing
  boundary/field evidence, mixed crops, and duplicate idempotency keys.
- Complete versus partial layout snapshots and atomic failure injection at each
  persistence boundary.
- One OCR invocation per stage, timeout/cancellation settlement, and circuit
  breaker recovery.
- Every typed Gemma outcome, including successful-empty and policy-skipped.
- Independent-geometry proof and non-owning full-image sentinel invariants.
- Per-item MIME classification, PDF rendering, intent exclusivity, and durable
  batch-event idempotency.
- Review/crop graph settlement, source-versus-crop presentation, deadline/lease
  races, legacy status mapping, preference recovery, and startup isolation.

### Integration and failure tests

- Process death before/after durable source acceptance, every stage claim,
  layout child/evidence/crop persistence, verification, review, and commit.
- Duplicate WorkManager delivery, duplicate cold/warm intents, simultaneous
  retry/deadline, source revocation, missing crop, OCR/model timeout, malformed
  model output, database interruption, and corrupted preferences.
- Scanner, gallery, Smart Capture, all camera routes, share, mixed share,
  multi-image batch, and PDF pages create equivalent durable sessions.
- No legacy writer runs in authoritative routing; shadow retains exactly one
  legacy writer and one non-writing candidate comparison.

### Device corpus

Run the supplied screenshots on the physical Moto G82 through the real UI.
Capture source/APK/installed hashes, package/version, mode/gates, run/session/
revision/candidate IDs, source durability, stage leases/attempts, OCR count and
spans, Gemma typed outcome/model/latency, geometry provenance, crop identity,
bundle result, commit/review state, Home state, and before/after Coupon rows.

## Hard acceptance gates

- Zero duplicate Coupon commits or candidate terminal commits.
- Zero full-image, partial, mixed, ambiguous, stale, or superseded writes.
- Zero cross-card code or expiry associations.
- Zero accepted sessions with an unreadable/non-durable source.
- Zero incomplete layout revisions interpreted as complete.
- Zero unbounded stage retries or live sessions stranded after lease/deadline.
- Exactly one OCR pass per persisted stage attempt and a typed outcome for every
  Gemma decision.
- Exactly one intake event/session per source and one navigation consumption per
  intent; mixed MIME/PDF behavior is correct per item.
- Review/crop/session/Coupon links remain consistent after every injected crash.
- Schema 22 exports and migrations 19/20/21 -> 22 pass.
- Focused tests, full Java 17 `:app:testDebugUnitTest`, `:app:assembleDebug`,
  Android-test assembly, invariant checker, `git diff --check`, smoke harness,
  and physical-device corpus all pass.
- Auto-save release gates remain closed until the full evidence packet passes.

## Dependencies and commit sequence

This master plan does not authorize a Developer directly. Every commit requires
a fresh Planner acceptance packet proving the current first loss and specifying
the exact canonical subject below, a verbatim canonical problem statement,
exact file/hunk scope, ownership, tests, rollback, and acceptance evidence. The
orchestrator must accept that packet before Developer starts; Tester verifies
the resulting commit independently. Implement as fourteen separable commits:

1. `Make candidate commits and stage claims atomic`
2. `Persist durable processing sources before acceptance`
3. `Commit complete layout revisions atomically`
4. `Box OCR execution with durable typed outcomes`
5. `Record typed Gemma execution diagnostics`
6. `Require independently measured candidate geometry`
7. `Route every capture source through one intake owner`
8. `Classify shared items and persist batch handoffs`
9. `Settle review graphs and processing deadlines atomically`
10. `Isolate legacy processing statuses`
11. `Recover secure preferences to safe defaults`
12. `Isolate optional application startup failures`
13. `Prove pipeline recovery with crash and device tests`
14. `Record production pipeline remediation evidence`

The subjects are canonical, not suggestions. Each slice owns only the minimum
cohesive files/hunks named by its accepted packet. OCR and Gemma remain separate
because OCR evidence is authoritative exact text while Gemma outcomes are
diagnostic visual-assistance evidence. Secure preference recovery and startup
isolation also remain independent failure domains.

Phase 1 precedes later worker changes; Phase 2 precedes asynchronous intake;
Phase 3 precedes model acceptance evidence; Phase 4 depends on durable source
contracts; Phase 5 depends on atomic claims/commits; Phase 6 can proceed after
the control-plane contracts stabilize.

Implementation status: Phase 1 atomic stage ownership, Phase 2 durable
source-before-acceptance and atomic layout snapshot persistence, and Phase 3
single boxed OCR evidence, typed Gemma layout/field diagnostics, and direct
geometry measurement lineage are implemented in the working tree and await
independent Tester acceptance. The remaining phases and physical-device
acceptance are not complete.

Phase 4 unified durable media intake is also implemented in the working tree:
schema 22 owns typed batch/items, per-URI MIME and PDF rendering are centralized,
external intents have one owner, and batch navigation is consumed once. It
awaits independent Tester acceptance.

The accepted Phase 4 correction scope is limited to the durable intake entity
and migration, media orchestrator, coordinator idempotency contract, migrated
upload/batch adapters, invariant rules, focused intake/coordinator/migration
tests, schema 22 export, and this documentation/knowledge-base entry. The
correction adds token-and-expiry ownership to every mutation, resumable STAGING,
stable item-to-session recovery, complete PDF-page handoff, and persisted source
type presentation. It does not change extraction, model, Home, or release gates.
Normal persisted-batch load/process entrypoints perform expired-STAGING recovery
after process restart, and an owned settlement records the actual row count after
PDF page expansion. Generated multipage/corrupt PDF instrumentation fixtures and
explicit unique-index/primary-key migration assertions cover those contracts.

Phase 5 review/lifecycle settlement is implemented in the working tree without
a schema change. User crop supersession and review accept/reject settle the
active revision transactionally; source diagnostics and nullable owned crops are
separate presentation types; authoritative deadlines and restart recovery honor
live leases; and an explicit compatibility boundary isolates legacy statuses.
The existing three Home tabs and their lifecycle actions are preserved.
The follow-up race closure uses owner-unique crop artifacts with cleanup,
durable SELECTED verification recovery, mutually exclusive review
commit/reject CAS transitions through the shared commit boundary, and absolute
deadline lease revocation. Legacy rows remain unchanged by every candidate
action. This remains schema-22 behavior and does not alter extraction or intake.

## Rollback

Keep single- and multi-auto-save gates closed. Emergency rollback sets the
configured candidate mode to `OFF`; the effective state performs no candidate
Coupon writes. Cancel versioned schema-22 unique work and transactionally settle
owned/live leases to a typed cancelled/failed outcome so no late worker can
mutate state. Retain affected sessions and candidates as visible
failed/review/dismissible items with their sources and evidence intact.

If product compatibility explicitly requires the legacy writer, that is a
separate rollback: configure `SHADOW`, enforce zero candidate writes, and permit
exactly one legacy writer. Prove one intake event, one legacy execution, and no
duplicate user-visible notification before using it. Neither rollback deletes
Coupon data, candidate history, source artifacts, evidence, or legacy rows.
Schema 22 remains installed and readable; no Room downgrade is attempted.

## Explicit exclusions

- No brand- or coupon-specific rules.
- No detector rewrite.
- No Coupon entity/product redesign beyond the additive control-plane migration.
- No fourth Home lifecycle tab.
- No deletion or automatic backfill of legacy data.
- No auto-save gate opening.
- No unrelated UI, navigation, model-download, or design-system redesign.

## Documentation patch manifest

This planning work is docs-only. Its final commit must stage only:

- `docs/superpowers/plans/2026-08-13-production-pipeline-execution-remediation.md`
- the exact 2026-08-13 remediation-plan hunk in
  `docs/knowledge-base/dynamic-memory.md`

The pre-existing dirty baseline prevents attributing any other modified or
untracked file to this documentation slice. Do not use broad staging.

# Candidate Verification Scheduler Idempotency Postmortem

Date: 2026-08-21

Incident/failure: recovery and user-crop paths could call candidate verification
scheduling repeatedly. Unique lane naming serialized WorkManager execution, but
it did not prove that the same candidate request had not already been appended.
Concurrent callers could both observe the same database state and enqueue
duplicate candidate work.

First loss: `enqueueChain` treated a unique session/revision lane as sufficient
deduplication and did not atomically inspect stable per-candidate work identity
before appending a batch.

Root cause: query and enqueue were separate operations with no scheduler-level
critical section, and enqueue completion was not awaited before another caller
could repeat the decision.

Correction: one process-local mutex now covers stable candidate-tag inspection,
missing-work selection, chain construction, and awaited WorkManager enqueue.
Only candidates without active tagged work are appended. Every appended batch
uses the existing session/revision/pipeline lane with `APPEND_OR_REPLACE` and is
ordered `fresh Gemma preflight -> missing candidate workers`. The verification
sequence deadline is calculated from every remaining candidate, preserving the
full queue budget even when only part of the chain was missing.

Safety: work identities, stage deadlines, extraction authority, schema, UI,
and automatic-save gates are unchanged. The mutex is an in-process admission
guard; WorkManager stable tags and unique work remain the durable process-death
boundary.

Evidence: focused tests cover fresh-preflight ordering, repeated concurrent
enqueue while the first operation is incomplete, appending a newly missing
candidate to an active lane, and recovery/user-crop call sites with completed
WorkManager futures. Physical-device scheduling evidence remains a separate
Tester responsibility.

# Internal Divider and Verification Deadline Postmortem

Date: 2026-08-20

Incident/failure: A repeated coupon surface could be cropped at an internal
body/footer divider instead of its outer boundary. Independently enqueued
candidate workers then competed with a session-wide 180-second mutating
deadline, allowing one slow member to invalidate unrelated work.

First loss: The visual detector accepted the nearest four-edge rectangle using
continuity and corner evidence without asking whether its vertical outer rails
continued past the supposed closing edge. Worker orchestration then fanned out
candidate jobs and scheduled one deadline before layout ownership or candidate
count was known.

Root cause: Geometry had no typed distinction between a closed rectangle and a
closed full surface. Runtime control had candidate-specific identities but no
single durable per-session execution lane or stage/attempt generation.

Why previous process missed it: Exact fixtures asserted candidate counts and
coarse completeness but did not assert full-surface closure. Worker tests
covered individual idempotency and lease expiry, not simultaneous candidates,
late writes across two sessions, or a deadline sized from remaining members.

Prevention added: A pure pixel `FullSurfaceClosurePolicy` classifies internal
divider rectangles as non-owning and continues outward to the enclosing
surface. Verification now uses one deterministic WorkManager chain per session,
revision and pipeline version, a same-session lease permit, stage-attempt and
remaining-sequence watchdog generations, and CAS-owned diagnostic writes.
Sequence identity is monotonically allocated in the existing stage-event
ledger from the layout revision and ordered remaining candidate IDs. An
unchanged set reuses the same `KEEP` deadline; a changed same-count set advances
the generation. Expiry reconciles session state in the same Room transaction
as lease, event, and candidate failure. Complete same-plane peer overlap is a
typed ownership rejection, crop padding is applied only after zero-overlap
isolation, and an impossible crop stops before OCR or field Gemma. A first
field-Gemma timeout marks shared recovery required, so later siblings skip
instead of independently recovering the engine.
Foreground waiting is presentation-only; intake no longer schedules the old
mutating deadline.

Remaining prevention gap: Physical-device replay with the retained screenshot
corpus is still required. Automatic save gates remain closed until Tester
proves the exact build, Gemma/OCR stage evidence, expected crops, zero cross-card
field ownership, and absence of late writes under real process timing.

## Request admission and deadline ownership follow-up

The shared Gemma runtime previously serialized public `prepare` and `infer`
methods, but inference created its artifact and runtime emitted `STARTED` before
the request lifecycle owned the admitted critical section. A queued caller's
cancellation could therefore be confused with native execution, while a
session-wide verification deadline could revoke the currently executing
candidate attempt.

Gemma request admission now owns the complete artifact, endpoint,
`activeFailure`, response deadline, cleanup, and termination lifecycle. Logs
distinguish `QUEUED`, `ADMITTED`, native `STARTED`, and `COMPLETED`; queue wait
and native response elapsed are separate values. Cancellation before admission
never enters request cleanup and cannot clear the active request's failure
owner. No timeout value or engine policy changed.

Recovery reset is part of the admitted prepare request. It waits behind any
active inference, then terminates the old endpoint and prepares the replacement
without exposing either endpoint or `activeFailure` to a queued caller. The
explicit `invalidateHealth` administrative action still calls immediate
shutdown intentionally; callers use it to invalidate or remove runtime state,
not as inference recovery.

Verification-sequence expiry now returns `APPLIED`, `STALE`, `NO_REMAINING`, or
`DEFERRED_ACTIVE_ATTEMPT`. A live current candidate-verification lease causes a
transactional zero-mutation defer; that candidate's attempt watchdog remains
the only deadline allowed to settle it. The sequence worker records the typed
resolution and still completes successfully, preventing stale WorkManager
delivery from becoming a retry storm.

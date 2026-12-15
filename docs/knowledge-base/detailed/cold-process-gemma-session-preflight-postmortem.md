# Cold-Process Gemma Session Preflight Postmortem

Date: 2026-08-21

Incident/failure: a new app process could read persisted Gemma health as READY
while its native gateway endpoint had not been prepared in that process. The
session preflight used a recovery-only gate, so ordinary READY state bypassed
preparation and the first field worker discovered the cold runtime too late.

First loss: durable model health was treated as proof of process-local native
readiness. SharedPreferences correctly described the installed model's last
health result, but could not describe the lifetime of an in-memory endpoint.

Root cause: runtime health and current-process readiness were represented by
one persisted state. The durable preflight lane existed, but it did not invoke
the existing prepare plus 32x32 health-probe lifecycle for a cold process.

Correction: `GemmaVisionRuntime.ensureCurrentProcessReady()` uses one mutex and
a process-local verified flag to coalesce the existing engine prepare and 32x32
health probe. Successful inference also proves current-process readiness;
failure or explicit invalidation clears it. `GemmaVisionControl` exposes the
dedicated enabled-user `prepareSessionInference()` method, and only
`CandidateGemmaPreflightWorker` calls it. Candidate worker `gate()` checks stay
passive. Persisted `READY` and `RECOVERY_REQUIRED` state may enter this session
prepare path. An enabled, installed `NOT_TESTED` state also enters exactly one
non-recovery health probe so a fresh install can establish its first durable
health result. Failed, incompatible, missing, and disabled states remain typed
zero-preparation denials. Explicit ordinary health checks share the same runtime
mutex, preventing overlap with session preparation.

Device follow-up first loss: layout resolution asked the adjudicator for a
passive inference gate before the later field-preflight worker was scheduled.
An installed `NOT_TESTED` runtime was therefore denied at layout even though
session preflight could now verify it. The layout engine now calls the clearly
named `prepareLayoutSessionInference()` boundary exactly once; it delegates to
`GemmaVisionControl.prepareSessionInference()`. Typed denial still returns the
existing safe layout fallback with no inference, geometry promotion, or Coupon
write. Ordinary field inference gates remain passive.

Follow-up first loss: the health probe still carried an independent 30-second
response deadline while ordinary field Gemma inference used the centralized
`VisionRuntimePolicy` response budget. A healthy slower device could therefore
finish after 30 seconds but before the normal bounded response deadline, be
misclassified as failed, and safely block every later candidate field request.
The preflight lease inherited that shorter special-case deadline.

Follow-up root cause and correction: health timing duplicated inference policy
inside `GemmaVisionRuntime`. Health and recovery probes now use the same
`VisionRuntimePolicy.fieldLabelResponseTimeoutMs` as ordinary field inference,
and `CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs(policy)` derives its
lease from that same policy value plus engine preparation and the existing
handoff/persistence grace. There remains one admitted 32x32 probe, no retry,
no bypass, typed failure/recovery, and zero Coupon or evidence writes.

Evidence: focused tests cover twenty concurrent installed `NOT_TESTED` callers
sharing one non-recovery prepare/probe, a later warm no-op, exact 32x32 probe
options and deadlines, disabled-user zero work, passive ordinary gates, and
explicit zero work for `FAILED`, `INCOMPATIBLE_RUNTIME`, and `NOT_INSTALLED` health.
They also cover durable worker replay, the exact derived preflight budget, and
a captured policy above 30 seconds but within the ordinary response budget
without real-time sleeping. Physical-device replay remains Tester's separate
acceptance gate.

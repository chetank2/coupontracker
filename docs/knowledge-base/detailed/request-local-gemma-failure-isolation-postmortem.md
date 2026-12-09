# Request-local Gemma failure isolation

## Failure

During the frozen 65-image Moto G82 corpus run, case D007 returned a typed
`FRAMING_INVALID` response. The response was correctly rejected, but
`GemmaVisionRuntime` recorded the request failure as global runtime `FAILED`.
The control gate then denied layout Gemma for D008 through D065 with
`HEALTH_CHECK_FAILED`.

The first loss was failure classification, not coupon geometry: one malformed
response disabled 58 later requests even though it did not prove that the model
engine was unhealthy.

## Correction

Inference failures now have three dispositions:

- Request-local: context overflow, output limit, truncation, invalid framing,
  and invalid JSON. The current request still fails and routes safely to review,
  but persisted engine health and the healthy endpoint are preserved.
- Recovery required: timeout, service death, cancellation/lost engine state,
  streaming unavailability, and unknown ordinary inference failure. The next
  session uses the existing serialized, one-shot recovery probe.
- Permanent runtime: deterministically identified runtime/OpenCL
  incompatibility. A failed recovery health probe may also persist `FAILED`.

Success and failure health settlement occurs while the shared gateway admission
lock is still owned. A queued sibling rechecks runtime health only after that
settlement and cannot start on an endpoint already marked for recovery. Generic
messages containing words such as `unsupported` are not sufficient proof of a
permanent runtime incompatibility.

Malformed model output never becomes accepted data. This change only limits
the blast radius of the failure.

## Architectural rule

Request validity and runtime health are different facts. A request-output
parser failure cannot change global engine health unless a separate bounded
health probe also fails.

## Evidence and tests

Focused tests cover:

- every request-local generation failure preserving `READY`;
- streaming unavailability entering `RECOVERY_REQUIRED` and performing one
  recovery probe;
- unknown inference failure entering bounded recovery instead of `FAILED`;
- a failed recovery probe remaining terminal;
- OpenCL/runtime incompatibility remaining permanent.

The unchanged frozen corpus must be rerun after the focused and full build
checks. Before the full rerun, D007 followed by D008 and D009 must prove that a
malformed response no longer denies later sessions.

## Remaining risk

This correction does not improve candidate geometry, detector availability,
field-role accuracy, latency, or reviewed saving. Those remain separate phases.
Automatic save stays closed, and expiry behavior remains unchanged.

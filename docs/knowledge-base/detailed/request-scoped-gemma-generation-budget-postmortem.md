# Request-scoped Gemma generation budget postmortem

## Incident

On the Moto G82, rough-layout recovery for a multi-card screenshot was admitted
but produced no response before the 150-second layout deadline. The engine used
one global 1536-token KV-cache budget for health, layout classification, rough
layout, and field-span labeling.

## First loss

The first loss was the native request contract, before geometry validation:
the compact rough-layout schema had no request-specific generation bound. The
subsequent full-image sentinel and zero Coupon writes were the correct safe
failure outcome.

## Correction

Gemma requests now carry a typed request kind and schema-derived token budget
through the runtime, gateway, AIDL service, and native engine. MediaPipe's
`maxTokens` is a total input-plus-output KV-cache length, so every budget keeps
a fixed bounded allowance for the image and prompt before adding the maximum
strict-schema response size. The native engine is reused only when its token
budget matches; otherwise it is recreated under the new bound.

Health, measured-proposal classification, rough-layout recovery, and field-span
labeling therefore cannot inherit one another's context limits. Admission,
timeouts, one layout recovery per revision, deterministic boundary refinement,
OCR exact-value authority, and zero-write safe failure are unchanged.

## Quality and remaining risk

Focused policy/runtime/engine/model tests prove typed propagation and bounded
engine reuse. This is stronger than increasing the timeout because it limits
the work requested from the native generator. Device proof is still required:
the retained multi-card fixture must complete a rough-layout request, refine a
measured surface, and remain review-only unless the user commits it. Malformed
or timed-out output must continue to create no Coupon.

## Device budget evidence

Physical-device replay established two distinct rough-layout outcomes. A clean
request completed generation in 83 seconds but returned a fenced strict-schema
JSON object, so the direct-object-only envelope rejected it. A grid request using the former 1280-token rough
budget reached the fixed 150-second deadline without completing. The rough
schema permits at most eight seed rows, a 48-token schema envelope, and 48 tokens
per row. The final request-aware contract therefore gives rough layout a
432-token output limit; prompt and visual input are accounted separately inside
the fixed 1536-token engine context.

The envelope parser accepts either one direct JSON object or exactly one object
inside an otherwise-empty `json` or plain Markdown fence. It rejects prose,
trailing content, multiple objects, and malformed fences before strict schema
and geometry validation. Parser semantics, the 150-second deadline, one layout request per revision,
admission, and zero-write safe failure are unchanged. Parse failures now log
only stable typed code, envelope, byte count, and stage; raw model output and
coupon text are never logged.

## Request-aware context and completion

The follow-up separates MediaPipe's 1536-token engine context capacity from
each strict schema's output allowance. After creating a session, the runtime
uses MediaPipe 0.10.27 `sizeInTokens(prompt)` for the real prompt size and
reserves 256 bounded tokens for the single downscaled visual input. A request
is rejected before inference when prompt tokens, visual allowance, and its
output budget cannot fit the engine context.

Health keeps a bounded non-JSON response. Measured classification, rough
layout, and field-span labeling use the SDK's asynchronous progress listener.
Generation is cancelled after one syntactically complete direct/fenced JSON
envelope or when the request output limit is reached. Context overflow,
output-limit exhaustion, truncation, and missing streaming/token APIs cross the
service boundary as typed content-free failures. Existing response deadlines,
admission, retry policy, parser semantics, and zero-write behavior are
unchanged.

Focused pure tests cover context arithmetic, schema output limits, direct and
fenced streaming completion, output-limit failure, non-JSON health completion,
and typed remote failure reconstruction.

Moto device replay then proved that `sizeInTokens(streamedText)` is not
re-entrant inside MediaPipe's `ProgressListener.run`: the exception crossed JNI
and caused `SIGABRT` before the Kotlin safe-failure boundary could run. The
callback now performs only non-throwing chunk accumulation, structural
JSON/done-state updates, and signalling. The owning generation thread performs
cancel after the callback yields, waits for native Future settlement, then
calls `sizeInTokens` exactly once on the accumulated response and applies the
typed output limit. No character-derived token approximation was introduced.
Fresh exact-APK device proof remains required.

## Measured-layout v2 response allowance

Measured proposal classification previously allowed only 64 output tokens for
one proposal because its v2 JSON envelope had no independent allowance. The v2
contract has a fixed `{"v":2,"p":[...]}` envelope and each bounded proposal
row contains ID, role, completeness, foreground, modal, and confidence fields.
Its output policy now reserves 48 tokens for the fixed envelope plus 64 tokens
per proposal: 112 for one proposal and 816 at the existing twelve-proposal
maximum. The maximum remains below the fixed 1536 context after the documented
256-token visual allowance, before measured prompt admission is evaluated.

Typed native failures now log and cross AIDL with only code, request kind,
prompt tokens, output tokens, maximum output tokens, and context capacity.
Neither prompts, responses, nor coupon text enter diagnostics. Context sizing,
visual allowance, timeout, strict parser, geometry ownership, and automatic-save
behavior are unchanged.

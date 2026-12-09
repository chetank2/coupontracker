# Field-label schema and private diagnostics postmortem

## Incident

On a physical-device clean-coupon run, crop OCR extracted candidate-local exact
values and field Gemma completed with structurally closed JSON. The field
verifier nevertheless returned `MALFORMED`, the candidate retried, and no field
evidence was settled. The runtime log exposed the exact compact OCR anchors but
did not expose a stable schema failure category.

## First loss

The field prompt named the compact keys but did not state every JSON type and
the no-extra-key rule with the same precision as the strict parser. When the
response was rejected, the verifier derived a reason from arbitrary exception
text and the worker's retry settlement replaced it with a generic retry reason.

The captured device evidence proves a schema rejection, but it cannot honestly
identify which key or type was wrong because that category was not recorded.

## Root cause

The model contract, parser contract, privacy boundary, and durable diagnostic
contract were separate conventions instead of one typed boundary:

```text
validated crop plus bounded OCR span IDs
-> exact 12-key Gemma classification response
-> strict typed parser
-> content-free failure code or role projection
-> durable worker settlement
```

## Correction

- The field prompt requires exactly the 12 compact keys and explicitly defines
  string, boolean, numeric, and string-array types.
- The active candidate verifier calls the strict parser entry point. Parser
  failures expose only a stable enum code; they never include response text,
  OCR text, coordinates, or span IDs.
- The strict entry point accepts only whitespace around one complete root JSON
  object. Fences, preambles, trailing prose, concatenated objects, and truncated
  JSON are rejected; legacy parser entry points keep their compatibility rules.
- The model adapter logs prompt and anchor sizes only. It no longer logs exact
  OCR anchors. The legacy compatibility field reader likewise logs response
  size and typed outcome, never raw `canonicalJson` content.
- Candidate retry state, bundle state, stage settlement, and final session
  failure preserve the same typed visual reason instead of collapsing it to
  `CANDIDATE_RETRY_PENDING`. The failure policy has no Coupon-write authority.
- Static invariants prevent exact OCR-anchor logging and require the typed
  strict-parser route.

## Authority unchanged

Gemma still assigns semantic roles and visual states only. It cannot provide
exact store, offer, code, expiry, coordinates, or save authority. Exact values
remain copied from candidate-local persisted crop OCR spans. Numeric model
confidence remains diagnostic only. Geometry, expiry calculation, rollout,
timeouts, and automatic-save gates are unchanged.

## Remaining proof

Focused source tests and static invariants are necessary but not device proof.
The exact rebuilt APK must reproduce the clean-coupon run and show either a
conforming field response reaching bundle validation or a specific content-free
schema code. A review-only candidate must then be explicitly saved through the
normal reviewed-candidate flow to prove end-to-end persistence.

## 2026-08-24 follow-up: request aliases preserve the durable evidence boundary

The strict schema was necessary but the first transport still placed long,
durable OCR evidence IDs in the model request. Generic anchor compaction could
then cut a structured row or retain too few complete rows, while a field-model
timeout was marked retryable even though the shared Gemma runtime had already
entered `RECOVERY_REQUIRED`.

Field labeling now creates deterministic request-local `S1..Sn` aliases in
crop-relative visual order. The request records source, transmitted, and
omitted span counts plus explicit completeness/overflow state. Only complete
alias, bounds, and OCR-text rows are eligible for the bounded field prompt.
Overflow does not suppress inference for real crops with many spans, but it can
verify only when the response resolves store, offer, and every state-required
or crop-OCR-grounded code or expiry role from the transmitted aliases. OCR-
grounded code or expiry also deterministically contradicts a model
`NOT_VISIBLE` state. Otherwise the request settles
typed review with zero writes. Generic field transport never logs or sends
durable evidence IDs. A conforming response is validated for unknown,
invalid, duplicate, and cross-role aliases, then translated back to the exact
durable candidate OCR IDs before role projection or evidence persistence.

A field timeout now has the single content-free reason
`VLM_TIMEOUT_RECOVERY_REQUIRED`, carries the typed shared-runtime block reason,
and requests durable review rather than immediate inference retry. The existing
response timeout, image size, OCR exact-value authority, geometry rules, Room
schema, rollout policy, and save gates are unchanged.

## 2026-08-24 follow-up: native completion and strict parsing share one envelope

A fresh device run produced the required field object inside an otherwise-empty
`json` Markdown fence. Native streaming treated that fence as structurally
complete but returned the fenced bytes, while the strict field parser accepted
only a direct object. The first loss was therefore response framing between two
different validators, not field schema, OCR, crop ownership, or model absence.

Native completion and `FIELD_SPAN_LABELING` parsing now use one strict envelope
normalizer. It accepts only a direct object or an otherwise-empty `json` or
unlabeled fence containing exactly one object, and always returns the canonical
direct object plus typed framing metadata. Prose, suffixes, concatenated
objects, unsupported fences, incomplete structure, and balanced malformed JSON
remain typed failures. Completion waits for the native done signal so a later
suffix cannot be silently hidden by early cancellation. Logs contain only
framing, syntax/schema categories, and sizes; never response content or OCR.

The shared boundary uses its own strict JSON grammar rather than `org.json` as
the syntax authority. Unquoted or single-quoted keys, comments, alternate
separators, trailing commas, invalid escapes or surrogates, non-finite/hex/
plus-prefixed/leading-zero numbers, control characters, and duplicate object
keys are rejected before `JSONObject` can apply its lenient coercions.
Digits and hex escapes are ASCII-only; Unicode numeral categories cannot enter
numbers or `\\u` escapes. Validation is also bounded to 16 KiB and 64 nested
object/array levels so malformed model output cannot create unbounded parser
work or recursive stack growth.

This correction does not change the prompt, model, generation or response
timeouts, retry ceiling, image handling, OCR exact-text authority, geometry,
rollout, or save gates. Focused source tests include fenced streaming through
the strict field parser; exact-APK physical-device replay remains required.

## 2026-08-24 follow-up: bounded visual failure ends in durable review

A physical-device field run produced the same typed malformed response on all
three durable attempts. The retry ceiling worked, but the terminal settlement
converted the owned crop from unresolved visual evidence into `FAILED` and a
later `ATTEMPTS_EXHAUSTED` delivery repeated that failure path. No Coupon was
written, but the user lost the intended review recovery.

The first loss was the worker settlement policy, not OCR, geometry, the field
prompt, or the strict parser. A retryable visual failure used the generic
worker failure terminal action after attempt three, and exhausted-claim replay
bypassed candidate-aware review reconciliation.

Candidate visual failures now retry on durable attempts one and two, then keep
the same typed reason while settling the candidate and bundle as
`REVIEW_REQUIRED`/`REVIEW` on attempt three. Exhausted authoritative claims use
one idempotent `CandidateSessionFinalizer` Room transaction: an uncommitted
selected/extracting crop becomes review-required, committed peers are left
unchanged, and the session settles only after all current-revision peers are
settled. Shadow remains zero-write and completes with an internal failed
candidate; an unexpected `OFF` worker remains a typed failure. Automatic save
gates are unchanged.

Worker logs now correlate only work UUID, session/candidate identity, layout
revision, durable attempt, claim, terminal outcome, and WorkManager result.
They contain no coupon, OCR, prompt, or model-response content.

Quality is **Durable** for the terminal lifecycle boundary: focused policy,
transaction, peer-pending, idempotency, committed-preservation, worker, lease,
and zero-write tests pass. Remaining risk is exact-APK physical-device proof of
the final `SUCCESS_REVIEW` lease and visible review session after three malformed
or timed-out visual attempts.

## 2026-08-24 follow-up: the field request declares its exact alias vocabulary

A physical-device field run passed native completion, strict JSON framing, and
the 12-key field schema, but role restoration rejected a non-exact alias. The
request had transmitted seven bounded aliases from 27 crop OCR spans. The first
loss was therefore the request/response identity contract, not crop geometry,
OCR absence, Gemma availability, framing, or repository persistence.

Every field request now begins with a generated `ALIASES` allowlist derived only
from the exact request-local rows actually transmitted. The prompt requires each
role-array item to equal one individually quoted allowlist item and forbids
trimming, joining, splitting, case changes, or rewriting. The transport accepts
the allowlist only when its aliases exactly match the following bounded rows in
order. Durable evidence IDs remain outside the model request and response.

Restoration remains deliberately strict: it does not repair a malformed alias.
Invalid format, unknown alias, and duplicate/cross-role selection keep distinct
reason codes and route to review with zero Coupon writes. Invalid-format evidence
adds content-free typed counts for lowercase prefix, surrounding whitespace,
leading zero, composite/delimited, or other format; per-role selection counts;
transmitted and omitted counts; and exact-known coverage booleans/counts. It
never records the alias, OCR text, model JSON, coupon values, or derived hashes.

The generated allowlist counts inside the existing 360-character field-request
limit, and the generation budget counts only transmitted aliases rather than the
allowlist header. Geometry, OCR exact-value authority, timeouts, retry policy,
Room schema, rollout mode, and save gates are unchanged. Focused JVM tests prove
allowlist generation/transport, exact rejection, content-free diagnostics, and
unchanged unknown/duplicate reasons. Exact-APK device replay remains required.

## 2026-08-24 follow-up: role selections are always strict JSON arrays

A later physical-device field run reached strict field parsing but returned a
role selection with the wrong JSON kind. The previous prompt described arrays
but supplied no complete neutral object to copy, and the parser collapsed every
wrong role kind into one type code. Retrying the same deterministic schema error
spent model time without creating new evidence.

The field prompt now contains one content-free, exact 12-key safe shape using
`LOW_CONFIDENCE`, `UNKNOWN`, `false`, zero diagnostic confidence, and four empty
role arrays. It explicitly requires `sr`, `dr`, `cr`, and `er` to remain arrays
for zero, one, or many selections. The generated request `ALIASES` list remains
the only permitted identity vocabulary; the template grants no field ownership.

Strict parsing still performs no scalar, null, object, or primitive coercion.
For each role key, a wrong JSON kind now produces a structured diagnostic with
only the role key and one category: null, string, number, boolean, object, or
other. It never includes the response, selected value, alias, OCR, coupon value,
or a hash. Blank/non-string entries inside a real array retain the separate
`ROLE_ID_INVALID` boundary.

Because a strict schema violation is deterministic for the completed response,
the candidate now enters durable review on its first attempt with zero Coupon
writes. Only transport or native inference exceptions remain retryable. Timeout
continues to require runtime recovery and review. No geometry, OCR authority,
database, rollout, or save gate changed. Focused JVM tests cover every role key
and wrong JSON kind, privacy/no coercion, immediate review, zero-write policy,
unchanged inference retry, and the proven prompt-size envelope. Exact-APK device
replay remains required.

## 2026-08-24 follow-up: user-crop recovery controls remain reachable

Moto G82 evidence exposed a presentation first loss after the durable recovery
route worked: on a 1080x2400 display the source preview occupied
`[40,185]-[1040,2240]` inside a fixed, non-scrollable column. The four boundary
sliders and `Use this crop` action were below the viewport, so the user could
not complete the existing safe recovery path. The ViewModel, normalized crop
coordinates, submission use case, and extraction authority were not the cause.

The crop screen now keeps its primary action in the `Scaffold` bottom bar,
makes the explanatory content and controls vertically scrollable, and caps the
preview at 420dp. The preview still preserves the source aspect ratio, and its
image and overlay share the same exact measured box, so normalized Canvas
coordinate mapping is unchanged. Each boundary control shows a bounded,
rounded percentage and exposes a boundary label plus percentage state to
accessibility services.

This is a presentation-only correction. It does not change crop values,
`UserCropViewModel`, `SubmitUserCropUseCase`, OCR, Gemma, candidates, evidence,
persistence, rollout, or Coupon-save gates. Focused JVM coverage verifies the
display percentage boundary; compilation and physical-device reachability of
all controls remain the relevant acceptance evidence.

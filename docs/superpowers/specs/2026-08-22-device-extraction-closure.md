# Device extraction closure

## Proven failures

1. A distinct foreground `ACTION_SEND` could be staged without creating a
   processing session because submission waited for Scanner navigation.
2. Rough-layout Gemma used the global vision context budget and timed out on a
   retained multi-card fixture.
3. A clean crop treated a confusable code character and a border glyph as
   sufficient exact OCR evidence.
4. A clean single-coupon crop completed field Gemma with a syntactically closed
   JSON response, but the active field parser rejected it as malformed. The
   device diagnostic recorded only `MALFORMED`, while a model adapter log
   exposed the exact crop OCR anchors.
5. Making that field schema explicit expanded the field prompt beyond the
   previously successful 1,136-character multimodal envelope, adding avoidable
   prompt work on the same constrained phone runtime.

## Accepted corrections

- Settle single-image external intake in the typed intent owner before
  navigation; keep durable source-hash replay idempotency.
- Give health, measured classification, rough layout, and field labeling
  separate schema-bounded Gemma context budgets.
- Run at most one alternate crop OCR pass for objectively weak or confusable
  evidence. Require exact two-pass code agreement and remove border glyphs only
  with geometric isolation proof.
- Give field Gemma one exact 12-key, typed span-ID-only response contract.
  Convert strict parser failures to stable content-free codes, persist the code
  through retry/final settlement, and never log OCR anchor or raw model content.
- Express that same contract compactly and keep the base prompt plus maximum
  retained OCR anchors at or below the measured 1,136-character envelope.

## Non-goals and invariants

- No merchant or corpus-value rules.
- No VLM exact-value authority or raw-coordinate ownership.
- No confidence-based save authority.
- No auto-save enablement in `AUTHORITATIVE_REVIEW_ONLY`.
- Timeout, malformed output, mixed crops, partial cards, and unresolved
  ownership remain visible review states with zero automatic Coupon writes.

## Acceptance

- Foreground shares A and B create distinct hash-correlated sessions; replay B
  reuses B.
- The retained multi-card request completes within its existing 150-second
  deadline and produces only deterministic-refined measured candidates.
- Ambiguous codes either gain exact OCR consensus or remain review-required.
- A malformed field response records a typed schema code without response or
  OCR text; a conforming response reaches bundle validation without changing
  OCR exact-value authority.
- A reviewed candidate commits exactly once with USER evidence.
- Java 17 unit tests, debug APK, Android-test compilation, candidate invariants,
  `git diff --check`, and physical-device evidence pass for the exact APK.

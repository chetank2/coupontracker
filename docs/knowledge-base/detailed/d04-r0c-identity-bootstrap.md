# D04 R0C identity bootstrap lesson

Date: 2026-10-07

Files changed: `scripts/d04_r0c/` and `docs/superpowers/specs/2026-10-07-e891-d04-recovery-verification.md` revision 3.

Why: D03 ended before D admission and its temporary evidence bytes are gone. The first loss for the replacement bootstrap was the absence of a bounded, current-device identity chain; the earlier R0 designs could not prove exact model milliseconds or distinguish fresh C0 log lines from stale ones.

What it solves: A new, one-shot host packet can derive identity and model-stat evidence from the committed C0 D01 snapshot, then run only C1-CAPTURE and C1-BASELINE after exact admission. The C0 snapshot reads the business database with `OPEN_READONLY` and emits counts and digests, without Coupon values.

How it works: The host wrapper uses fixed selector argv, process groups, streamed caps, timeouts, and zero retries. Two nonce-bearing log anchors bracket the C0 marker stream; the parser requires one PID and the admitted app UID. Identity components are validated in `MAIN`, `ENCODER`, `ADAPTER` order, while the C1 model-stat digest is computed in lexicographic `ADAPTER`, `ENCODER`, `MAIN` order, exactly as committed C1 source does. C0 and C1 Coupon hashes use different algorithms and are recorded separately.

How good it is: Good offline containment with focused adversarial tests. It is not device proof until an independently reviewed packet receives fresh R0C authority and completes once on the named phone.

Remaining risk: Device-specific admission output, logcat UID rendering, and connection stability are unproven until authorized admission. Any mismatch consumes R0C; a new plan and authority are needed. Four D recovery rows, post-D comparison, smoke launch, and production E2E remain unrun.

Tests/evidence: Host unit tests cover hang, output caps, descendant termination, anchor freshness, PID/UID mismatch, malformed/duplicate/stale markers, millisecond parsing, absent-role encoding, and digest ordering. See the R0C packet inventory and independent Tester result for exact revisions and hashes.

Independent-review correction: The first R0C parser accepted an arbitrary `IDENTITY_RECORD` body because it checked only the marker prefix. The earliest loss was the source parser, before any device action; the original tests exercised malformed neighboring markers but missed this field body. The repair requires the exact six-field record shape, committed schema/model version and source/assurance enum values, and hexadecimal digests, plus negative regressions for garbage, missing, extra, malformed, or wrong-identity fields. This closes that parser gap; independently verified exact-commit and live-device behavior remain separate gates.

Follow-up: Independently review and authorize R0C before any phone command. After a sealed R0C, prepare and review a separate D04 execution packet.

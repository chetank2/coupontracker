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

## D04 S04 host supervisor containment postmortem

Date: 2026-10-29

Files changed: This detailed knowledge-base record and the offline S04 packet at `/private/tmp/ct-e891-d04-exec-s04-20261029-r01`. No Android source or device state changed.

Why: The D04 S03 outer supervisor could terminate on an external signal before its `finally` block cleaned the D driver group. S03 was found unsafe during offline review and was never run on the phone.

What it solves: The S04 packet gives the row a client and an independent guardian. A gated driver cannot execute the D harness until the guardian has acknowledged the exact driver process group. Either surviving monitor can contain the driver when the other monitor is terminated, including by SIGKILL.

How it works: The client creates separate guardian and driver process groups, keeps a lease pipe open, sends the driver's PGID to the guardian, waits for an exact ACK, and only then sends GO to the gated driver. The guardian treats lease EOF as client loss. The client treats guardian exit as guardian loss. Both share the client's monotonic 390/420-second deadlines and require process-group absence before a PASS seal. The bounded D driver retains its internal child registry and evidence caps.

How good it is: Good offline containment for the accepted single-monitor failure model. Nineteen host-only bounds and lifecycle tests passed with the pinned Python 3.11.15 launcher under an escalated process-group permission profile. Independent Tester review and exact device behavior remain unproven.

Remaining risk: Simultaneous destruction of both monitors, host kernel failure, and power loss are outside the accepted fault model. S04 has no device authority until independent preparation review and a fresh exact S04 authorization. Four D rows, post-D Coupon comparison, retained-coupon smoke, and production E2E remain not run.

Tests/evidence: S04 `preflight.json`, `inventory.json`, `driver.diff`, `static-audit.json`, and `source-provenance.json` seal the offline packet. Synthetic tests covered client SIGTERM and group SIGKILL, guardian SIGTERM and SIGKILL, a guardian death before GO, gate EOF, output overflow, a TERM-ignoring driver at the short hard deadline, and successful dual-monitor completion. The short-deadline test exposed macOS `killpg` EPERM on a zombie-only group; S04 now treats that signal result as unresolved until the parent reaps the driver and an exact final listing proves absence.

Follow-up: Tester must independently inspect the exact S04 packet and run its host-only adversarial tests before any fresh device authority is requested. Stop at the first device admission or row failure; never replay a consumed attempt.

Postmortem required: YES.

- Incident/failure: S03's single outer supervisor had a termination path that could leave its D driver process group alive.
- First loss: The host outer-supervisor lifecycle boundary, before any D device action.
- Root cause: External SIGTERM or SIGKILL could end the sole cleanup owner before group absence was proven.
- Why previous process missed it: S03 tests exercised child, grandchild, and orphan cleanup from inside the wrapper but did not terminate the wrapper itself.
- Prevention added: S04's independent guardian, lease EOF/PGID ACK/GO gate, shared deadlines, final absence seals, and host tests that kill each monitor separately.
- Remaining prevention gap: Simultaneous monitor loss and host failure are outside the accepted model; independent Tester and live-device proof are still pending.

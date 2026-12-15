# Android release compatibility

Revision 1 · 2026-12-15 · Owner — CouponTracker orchestrator

The user requested completing release preparation. The orchestrator accepted
a local correction for nine release lint errors. Android users on API 24+
need a dark launch screen, safe local model validation, notifications only
when allowed, and reliable background verification through retries.

## Scope and acceptance

- Skip reminder delivery when permission is denied or revoked. Retain the
  preferences, system notification settings, scheduled and boot checks.
- Before native work, require a regular file whose canonical ancestry
  includes the private files directory, including on Android 7.
- Qualify the navigation bar icon style for API 27+. Preserve the dark
  unqualified base and the Android 12 splash.
- Use the public tagged WorkManager flow under the scheduling lock. Preserve
  enqueue completion, deduplication, leases and deadline handling. Record
  retry intent at the decision point so neither failure path advances a
  retrying sequence or changes coupon admission.
- Run focused regression tests, both unit variants, debug app and test APK
  builds, candidate invariants and release lint with zero errors. Record
  on-device permission and platform coverage separately. See the release
  compatibility postmortem in docs/knowledge-base/dynamic-memory.md.

HIGH risk because the worker settles durable verification state. Keep storage,
extraction authority, automatic save gates, minSdk and dependencies unchanged.
Exclude warning cleanup, suppressions, signing and deployment.

## Local delivery

Repository chetank2/coupontracker, origin. Branch codex/release-compatibility-fixes
from codex/archive-legacy-model-assets at
890410fe5382d08ae0d93a0ac289fb051a75075a. Local commit and independent
verification only. No publication, PR, merge or branch cleanup requested.
External CI and review policy are out of scope. Contain any regression by
reverting this single commit without touching user data or downgrading Room.

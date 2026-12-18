# Optional Gemma setup · revision 1 · 2026-12-17

## Product intent
CouponTracker Settings owns this change. The developer asked for reliable first use with and without Gemma after Indus reported unclear download justification and a self-test failure. A new user must be able to scan, review, save manually and open the Vault without completing model setup. Risk is HIGH because an uncaught setup error can interrupt use and block store verification.

## Scope and acceptance
Explain optional image checks, size and publisher access before download. Permit file import and normal Back navigation. Finish setup progress on returned and thrown errors, permit retry, respect cancellation and prevent overlapping work. Never claim readiness on failure. Retain user files and model choices. No changes to OCR, validators, automatic saving, licenses, credentials, privacy policy or database. The policy already identifies the developer.

Check unit regressions for exception paths, access refusal, failed checks, settings failure, retry and success. Run debug JVM tests, assemble debug and check whitespace. Independent acceptance needs a clean isolated install, OCR and manual save without Gemma, restricted/offline download recovery, failed check recovery, and a real compatible model check, enable and save. Verify persistence and duplicate handling. Record install identity separately and preserve personal app data. See the [failure record](../../knowledge-base/dynamic-memory.md). The April build and exact historical error remain unknown. No new analytics.

## Delivery
Local Android candidate only, chetank2/coupontracker origin, codex/gemma-layout-performance based on dae09bfa175263eca6acbf0f19d85d5e65cd5f73. Preserve branch. No Android publication, PR, merge or submission requested or authorized. Remote CI, review and post-merge work are out of scope. Revert this scoped commit to roll back. Store readiness requires separate release evidence.

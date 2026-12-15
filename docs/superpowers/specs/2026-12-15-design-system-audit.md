# Android design system and typography

Revision 1 · December 15, 2026 · Product owner — CouponTracker team

## Purpose

The user requested fixes for the design review findings and a consistent type system using no more than two families. The review found different coupon shapes, unrelated status colors and controls that could disappear on a photo. Readers had to switch between different letterforms and widely spaced labels across a single task. The product review drew on Spotify and Atlassian’s use of hierarchy through size and weight.

## Acceptance

- Use the existing DM Sans family for application text in Compose and XML. Keep platform glyph fallback, older Android support and OCR fonts. Set medium and small label tracking to 0.1 and 0.2 sp respectively, with equivalent tracking in legacy XML. Check code characters, rupees, fallback glyphs, theme controls, tabs and enlarged type.
- Align onboarding, Details and crop with the shared 14 dp coupon shape. Use 12 dp inputs, 16 dp generic cards, pill badges and the existing circular controls. Leave the Vault ticket geometry, expiry semantics, History spacing and reveal behavior intact.
- Use shared surfaces and matching foregrounds. Preserve readiness, warnings for missing dates, and quality thresholds. Keep camera guidance and preview controls legible over bright and dark content. Preserve crop geometry, paired outline strokes and zoom, pan and dismiss actions.
- Verify focused tests, full Java 17 debug unit tests, debug app and instrumentation builds and whitespace checks. Independent testing uses synthetic screenshots in light and dark modes, readiness and error states, image overlays, crops, and 1.6× text. Check text contrast of at least 4.5:1 and icon contrast of at least 3:1 for enabled controls.
- No changes to launch behavior, camera operations, capture routing, OCR, trust, models, data, settings storage, permissions or publishing. Do not import fonts, replace source images or change a user’s saved theme.

## Ownership and delivery

The Developer owns Compose and legacy presentation, shared styles, tests and the [prevention note](../../knowledge-base/dynamic-memory.md#android-design-system-and-typography). Tester independently verifies the exact local commit. Risk is MEDIUM because shared typography and controls affect multiple screens. Synthetic fixtures cannot establish live camera accuracy.

Work locally on codex/vault-ticket-states in chetank2/coupontracker (origin) at 456b07f65fd11aa02c608e09b0f73e0955fcaa57. Publication requested: NO. Remote CI, PR, merge and deployment are outside scope. Preserve all branches. Revert only this scoped commit if rollback is authorized. No material intake gaps.

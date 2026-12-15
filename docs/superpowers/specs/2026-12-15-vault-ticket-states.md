# Vault tickets by lifecycle

Revision 3 · December 15, 2026 · Product owner — CouponTracker team

## User request and outcome

The user supplied a four-state ticket reference and asked for every coupon to match it with more readable colors. The first revision replaced the single featured Active coupon. After seeing History on the phone, the user requested more space below its introduction and a clearer expired state. The user then flagged a blue cast against the black theme and inconsistent corner radii. A wallet user scrolling, sorting, searching or looking through History should recognize the same coupon and its status wherever it appears.

## Scope and acceptance

- Revision 3 supersedes the earlier square corners, cream badges and navy and rose palette. Use the shared neutral theme in light and dark mode. Apply BrandShapes.CouponCard (14 dp) to the top corners of the body and bottom corners of the stub. Keep the joining edges square, with the side notches, dashed seam, right-side contour, centered code and detached tilted used stub.
- Use Surface for active, loading and used tickets. Use SurfaceVariant for expired tickets and the used stub. Keep the shared OnSurface and OnSurfaceVariant text colors, Divider outline, Stroke seam and a subtle neutral contour. Use PillShape badges, with inverse emphasis on active offers and quieter neutral badges on expired and used ones. Used still takes precedence over expiry.
- Require at least 4.5:1 text contrast including over the contour, and 3:1 for the menu icon. Keep History introduction padding at 20 dp below and on both sides, with 8 dp above outside Search.
- Use the actual store, offer and supported conditions. Preserve short offers and distinguish local calendar days, missing expiry, expired and used. There is no date of use, so show “Used” without a time. Text can wrap and tickets grow for large fonts.
- Only live queue sessions get an empty ticket with an accessible status. Retain explicit Open or Retry controls where the existing policy permits. Preserve details, sort, search, filters, menu eligibility, code trust, masking and four-second reveal.
- Keep capture, extraction, storage, action policies, model behavior, saved data, details and other card consumers unchanged. No new tracking or production samples.
- Run mapper tests, full Java 17 debug unit tests, debug and Android test builds, and diff checks. Independent testing covers synthetic Compose fixtures for all states, second and filtered results, interactions, light and dark themes and enlarged text. Check rendered colors against shared theme tokens, the visible menu icon, rounded outer corners and open seam notches in both themes across all states. Record design inconsistencies elsewhere for later consideration without changing those screens. Inspect the captured test images and compare the History introduction gap in before and after phone screenshots before visual acceptance. See the [failure and prevention note](../../knowledge-base/dynamic-memory.md#vault-lifecycle-tickets).

## Delivery

MEDIUM risk because all wallet lists and reveal interactions share this renderer. The Developer owns presentation and regression tests. Tester independently checks the exact commit. Local commit only in chetank2/coupontracker (origin), codex/vault-ticket-states from main at 95182396fdd91348475375e8d9d4c78cfa9e61cd. Revision 2 starts at 20ce286304eeda9d2e4a44f0726f58d9fc8dbbe4 on the same branch. Revision 3 starts at a5b867912ce8798cf799e069e3850c6fd2be9241 on the same branch. Publication requested: NO. No PR, CI, remote reviews, merge or deployment planned or authorized. Preserve branches. Roll back by reverting this UI commit if authorized. No material intake gaps.

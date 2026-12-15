# Vault tickets by lifecycle

Revision 2 · December 15, 2026 · Product owner — CouponTracker team

## User request and outcome

The user supplied a four-state ticket reference and asked for every coupon to match it with more readable colors. The first revision replaced the single featured Active coupon. After seeing History on the phone, the user requested more space below its introduction and a clearer expired state. A wallet user scrolling, sorting, searching or looking through History should recognize the same coupon and its status wherever it appears.

## Scope and acceptance

- Home and the shared Compose wallet components own the layout. Show square corners, right-side contour artwork, side notches at the dashed seam, and a centered code stub. Keep active and loading tickets charcoal. Used tickets retain the detached, slightly rotated gray stub. Active and used tickets keep the cream status chip.
- In History outside Search, retain 20 dp side and 8 dp top padding on the introduction. Increase bottom padding from 8 to 20 dp. The phone screenshot showed the first ticket too close to the introduction.
- Only expired coupons use a navy body and stub (#273141), white store and offer, muted supporting text (#C3CDDC), and a rose badge (#642C30 on #FFDAD6). Soften the outline and dashes. Keep text contrast at least 4.5:1 even over the contour. Used still takes precedence over expiry. This supersedes the gray expired ticket and shared cream badge in revision 1.
- Use the actual store, offer and supported conditions. Preserve short offers and distinguish local calendar days, missing expiry, expired and used. There is no date of use, so show “Used” without a time. Text can wrap and tickets grow for large fonts.
- Only live queue sessions get an empty ticket with an accessible status. Retain explicit Open or Retry controls where the existing policy permits. Preserve details, sort, search, filters, menu eligibility, code trust, masking and four-second reveal.
- Keep capture, extraction, storage, action policies, model behavior, saved data, details and other card consumers unchanged. No new tracking or production samples.
- Run mapper tests, full Java 17 debug unit tests, debug and Android test builds, and diff checks. Independent testing covers synthetic Compose fixtures for all states, second and filtered results, interactions, light and dark themes and enlarged text. Check rendered colors in both themes, including the other lifecycle states as controls. Inspect the captured test images and compare the History introduction gap in before and after phone screenshots before visual acceptance. See the [failure and prevention note](../../knowledge-base/dynamic-memory.md#vault-lifecycle-tickets).

## Delivery

MEDIUM risk because all wallet lists and reveal interactions share this renderer. The Developer owns presentation and regression tests. Tester independently checks the exact commit. Local commit only in chetank2/coupontracker (origin), codex/vault-ticket-states from main at 95182396fdd91348475375e8d9d4c78cfa9e61cd. Revision 2 starts at 20ce286304eeda9d2e4a44f0726f58d9fc8dbbe4 on the same branch. Publication requested: NO. No PR, CI, remote reviews, merge or deployment planned or authorized. Preserve branches. Roll back by reverting this UI commit if authorized. No material intake gaps.

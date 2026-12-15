# Vault tickets by lifecycle

Revision 1 · December 15, 2026 · Product owner — CouponTracker team

## User request and outcome

The user supplied a four-state ticket reference and asked for every coupon to match it with more readable colors. Today only the first Active coupon gets a featured treatment. A wallet user scrolling, sorting, searching or looking through History should recognize the same coupon and its status wherever it appears.

## Scope and acceptance

- Home and the shared Compose wallet components own the layout. Show square corners, right-side contour artwork, side notches at the dashed seam, and a centered code stub. Use charcoal for active coupons, a darker gray than the reference for expired coupons and a detached, slightly rotated gray stub for used coupons. Keep strong contrast and a cream status chip in both themes.
- Use the actual store, offer and supported conditions. Preserve short offers and distinguish local calendar days, missing expiry, expired and used. There is no date of use, so show “Used” without a time. Text can wrap and tickets grow for large fonts.
- Only live queue sessions get an empty ticket with an accessible status. Retain explicit Open or Retry controls where the existing policy permits. Preserve details, sort, search, filters, menu eligibility, code trust, masking and four-second reveal.
- Keep capture, extraction, storage, action policies, model behavior, saved data, details and other card consumers unchanged. No new tracking or production samples.
- Run mapper tests, full Java 17 debug unit tests, debug and Android test builds, and diff checks. Independent testing covers synthetic Compose fixtures for all states, second and filtered results, interactions, light and dark themes and enlarged text. Inspect the captured test images before visual acceptance. See the [failure and prevention note](../../knowledge-base/dynamic-memory.md#vault-lifecycle-tickets).

## Delivery

MEDIUM risk because all wallet lists and reveal interactions share this renderer. The Developer owns presentation and regression tests. Tester independently checks the exact commit. Local commit only in chetank2/coupontracker (origin), codex/vault-ticket-states from main at 95182396fdd91348475375e8d9d4c78cfa9e61cd. Publication requested: NO. No PR, CI, remote reviews, merge or deployment planned or authorized. Preserve branches. Roll back by reverting this UI commit if authorized. No material intake gaps.

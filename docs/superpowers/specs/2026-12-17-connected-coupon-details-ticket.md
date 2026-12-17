# Connected ticket layout for Coupon Details

The owner identified their Adidas Galaxy 8 coupon in CRED as the design reference. I verified the exact phone screenshot they named, dated December 16. The reference places the artwork and offer details within one ticket separated by a tear line. The previous CouponTracker screen placed the image, details and code in separate sections.

- Outcome. Present the coupon image and details as one CouponTracker ticket. Use the same VaultTicket component as the Vault cards, with its transparent perforations. Fit the entire saved coupon image in the upper slot. Keep the matched original screenshot available in a separate view-only viewer and share only the saved coupon image. Put the redeem code and accessible Copy action inside the details section, and retain the header alarm.
- Workflow. Open saved Coupon Details from Vault, Search or History, including coupons with missing images or codes.
- Acceptance. Artwork leads the ticket and shares its horizontal bounds with the details section. Check both themes and narrow or large-text layouts. Preserve image viewer and share ownership, exact-code copy eligibility and reminder actions. With no saved image, use the same ticket with the offer in its upper slot and code below the seam.
- Boundaries. Use CouponTracker typography, colors and forms. Keep CouponTracker’s page chrome and use only the ticket section as inspiration. Preserve existing source provenance, user data, crop and extraction behavior, navigation, reminder policy, and Mark used. Do not embed the reference screenshot, brand assets or private coupon values in the app or fixtures.
- Risk. Medium, because the detail layout combines independently interactive sections.
- Target. Tested local commit on `codex/design-system-enforcement` from `b1300e17898d19a908cdc828e0a98563fd2f1d1e`.
- Rollback. Revert the local UI commit. No migration is needed.

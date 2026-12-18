# Image-first Coupon Details

The owner requested a retail coupon layout with the image first, coupon information next, and the redeem code paired with a copy icon. An alarm icon opens reminders from the header.

- Problem. The saved source image sits below coupon data and the reminder occupies a body row. The copy affordance is a full text action.
- Outcome. Coupon Details uses the established CouponTracker components with an image-first hierarchy, readable offer and expiry, and a copyable code. An accessible alarm icon opens the existing reminder sheet.
- Workflow. Opening a saved coupon from the Vault, Search, or History. Covers active, expired and used records, plus missing images, dates and codes.
- Acceptance. A saved preview precedes the offer and structured information. The existing image viewer and sharing stay available. A code-ready coupon displays an accessible copy icon, while an untrusted or absent code stays protected by existing copy rules. Header reminder enablement and scheduled reminder management retain the existing policy. Verify dark and light themes, narrow layouts and large type with source or test evidence.
- Boundaries. Preserve Edit, Mark used, usage summary, menu actions, saved data, reminder scheduling and extraction behavior. Use existing design tokens and a distinct CouponTracker visual treatment. No external redeem action, emulator, phone installation or publication in this change.
- Risk. Medium. Changes visual order and placement of an existing action.
- Target. One checked local commit on `codex/design-system-enforcement` based on `98a5a628731651cdcd11da2f89431e9522b2a60e`.
- Rollback. Revert the scoped local commit. No schema or data migration.

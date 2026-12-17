# Coupon expiry consistency for Indus 1.1.30

For the same saved expiry, Vault and Details should count the same number of local calendar days. Compare the actual instant first for expired coupons. Preserve Used precedence, absent expiry, the seven-day warning window and the existing full-date fallback. No changes to parsing, storage, reminders or extraction.

Verify with fixed local times, midnight and daylight saving transitions, debug and release builds, unit tests and native compatibility checks. Retain 1.1.29 for rollback. No publishing.

## Dated tickets

Details uses the Vault countdown for all future dates, including eight days or more. Only the first seven days use warning color. Keep the date row and legacy formatter fallback unchanged. Cover the actual ticket in a focused Compose test.

# UI State Matrix

The UI must display coupon values from field state and trust, not from raw
non-null values alone.

## Code

| State | Value | Display | Copy action |
|---|---|---|---|
| `PRESENT` | exact verified code | code text | enabled |
| `PRESENT` + `OCR_GUESS` | code text | code text with review state | disabled |
| `NO_CODE_NEEDED` | null | No code needed | hidden/disabled |
| `NOT_VISIBLE` | null | Not visible | hidden/disabled |
| `UNKNOWN` | null | empty | hidden/disabled |

Exact code becomes actionable only when trust is stronger than `OCR_GUESS` and
cleanup is not failed.

## Expiry

| State | Value | Display |
|---|---|---|
| `PRESENT` | verified date | formatted date |
| `PRESENT` + weak trust | date | formatted date with review state |
| `NOT_VISIBLE` | null | Not visible |
| `UNKNOWN` | null | empty |

Expiry must be attached only when it is inside the same proven owned crop as the
coupon.

## Verification Status

| Queue/status | UI status |
|---|---|
| WorkManager `QUEUED` | queued |
| WorkManager `RUNNING` | cleaning/verifying |
| WorkManager `BLOCKED` | queued |
| stale `PENDING`/`RUNNING` | needs clean |
| `FAILED` | needs clean |
| `CLEANED` + `needsAttention=false` | clean |
| `CLEANED` + `needsAttention=true` | review state |

## Trust

| Trust | Meaning | UI treatment |
|---|---|---|
| `UNKNOWN` | no field evidence | blank or neutral missing state |
| `OCR_GUESS` | OCR candidate without proof | review state, not actionable for code |
| `OCR_VERIFIED` | exact OCR inside owned crop | normal display |
| `VISION_STATE_VERIFIED` | absence/state verified | normal state display |
| `VISION_VALUE_VERIFIED` | vision-supported value | normal display except code still needs OCR exact support |
| `USER_CONFIRMED` | user confirmed value | strongest trust |

User-confirmed values must not be downgraded by later OCR, Gemma, cleanup, or
fallback passes.

## Ticket Wallet hybrid review, 13 December 2026

| State | Display and action | Authority |
|---|---|---|
| Reviewing a selected crop | Show the session source and highlight its validated crop when dimensions and orientation align. The expand action opens the viewer. | Save retains the candidate crop URI. |
| Strong reading | Show the field and its strong-match label. Keep the original expiry instant if the displayed day is unchanged. | The existing candidate review policy controls prefill. |
| Disputed or missing reading | Show field-specific guidance near the input. Show a suggested OCR reading only as a hint. Typing another code clears the selected alternative. | A suggestion neither prefills nor saves a value. The user must confirm missing code when required. |
| Saved coupon | Offer the original only when a single saved session matches the coupon ID and crop URI and its file is readable. Fall back to the saved crop. | The viewer is read-only and never replaces the saved image. |
| Manual or Edit form | Keep the task-specific save bar. Edit requires the requested saved record to be loaded. | Saving follows the existing form action. |

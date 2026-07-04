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

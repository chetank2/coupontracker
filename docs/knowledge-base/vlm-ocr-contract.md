# VLM/OCR Contract

This contract is the authority boundary for coupon extraction.

```text
Gemma/VLM owns visual structure and state.
OCR owns exact visible text.
Merge/save policy owns trust and overwrite authority.
```

## Pipeline

```text
full screenshot
-> visual ownership/layout
-> owned crop
-> crop OCR exact text
-> Gemma field-state verification
-> merge/save trust policy
-> review UI or clean coupon
```

Full-screen OCR may create candidates and evidence. It must not create clean
coupon truth when a modal, multi-card screen, or unproven foreground surface is
present.

## Layout Prompt Contract

Canonical source: `GemmaVisionPrompts.LAYOUT`.

Allowed output:

```json
{
  "layoutState": "MODAL_FOREGROUND",
  "confidence": 0.82,
  "cards": [
    {
      "active": true,
      "confidence": 0.81,
      "bounds": { "x": 0.12, "y": 0.24, "w": 0.76, "h": 0.42 }
    }
  ]
}
```

Rules:

- Layout pass must not return store, offer, code, expiry, or `fields`.
- Bounds must be measured normalized `0..1` values around the visible
  coupon/card/modal.
- Zero-size, malformed, copied/default, or low-confidence bounds are rejected.
- If unsure, return `LOW_CONFIDENCE` with `cards: []`.

## Field-Label Prompt Contract

Canonical source: `GemmaVisionPrompts.FIELD_LABELS`.

Allowed compact output:

```json
{
  "ls": "MODAL_FOREGROUND",
  "sv": true,
  "dv": true,
  "cs": "NO_CODE_NEEDED",
  "cv": true,
  "es": "NOT_VISIBLE",
  "ev": false,
  "conf": 0.8
}
```

Rules:

- Field-label pass classifies visibility/state only.
- It must not invent final store, offer, code, or expiry text.
- `sv`, `dv`, `cv`, and `ev` are authoritative visibility booleans when
  present.
- `cs=NO_CODE_NEEDED` is valid only when a no-code message is visible.
- Exact code value must be OCR-supported inside the owned crop.
- Expiry attaches only when expiry text is inside the same owned crop.

## Rejected Gemma Output

Reject or downgrade to review-only when:

- layout bounds are zero, malformed, default-looking, or low confidence;
- layout includes final coupon fields;
- field labels include placeholders such as `store`, `offer`, `code`, or
  `expiry` as PRESENT text;
- `cv=false` but a code value is proposed;
- `ev=false` but expiry is proposed;
- response confidence is unusable;
- multiple foreground groups compete without a single ownership proof.

## Save Trust Rules

- `UNKNOWN`: no usable evidence.
- `OCR_GUESS`: OCR text exists, ownership/trust not proven.
- `OCR_VERIFIED`: exact OCR evidence inside a proven owned crop.
- `VISION_STATE_VERIFIED`: Gemma verified an absence/state such as
  `NO_CODE_NEEDED` or `NOT_VISIBLE`.
- `VISION_VALUE_VERIFIED`: vision-supported value, still requiring OCR exact
  support for code.
- `USER_CONFIRMED`: explicit user edit/review confirmation only.

Weak OCR cannot overwrite verified or user-confirmed values. Review-only vision
failures must preserve useful existing fields and add review metadata instead
of replacing them with generic values.

# Candidate crop OCR quality recovery

## Failure

A clean candidate crop could contain a plausible redeem code whose OCR glyphs
were low-confidence or visually confusable. The field path treated one OCR
reading as exact authority. A separately bounded expiry retry also replaced the
whole crop OCR snapshot after field visual inference. Isolated border glyphs
such as a standalone `|` could enter reconstructed text even when their geometry
proved they were crop-edge noise.

The failure was generic OCR evidence quality, not a merchant or corpus value.
Blind substitutions such as `I` to `1` would merely hide the uncertainty and
could create a wrong redeem code.

## Correction

`CandidateCropOcrQualityPolicy` now evaluates candidate-local bounded OCR before
field visual inference:

- A labeled code with low-confidence evidence, confusable glyphs, or competing
  labeled values triggers at most one alternate OCR pass.
- Exact code authority requires identical sanitized OCR output from genuinely
  independent evidence. The current same-engine, same-bitmap retry can expose
  disagreement but cannot authorize a confusable code even when it repeats.
  Different, missing, multiple, or correlated values remain review-required;
  no character mapping is performed.
- Both readings and their rejection reason are retained as field proposals.
- A standalone bar glyph is excluded only when its own box is crop-border
  attached, glyph-sized, and geometrically isolated from every other OCR span.
  Punctuation within real text or adjacent to text is preserved.
- If the quality retry has already been consumed, later visible-expiry recovery
  terminates in review instead of starting another OCR loop.

Exact values remain OCR-owned. Gemma may classify roles over retained span IDs,
but cannot resolve conflicting exact readings or restore rejected noise.

## Evidence

Focused tests cover:

- `GIFTI5` versus `GIFT15` remaining ambiguous without substitution.
- a correlated repeated `WIN10` reading remaining review-required.
- two explicitly independent `WIN10` readings supporting the exact OCR value.
- exclusion of an isolated border `|` while preserving `Save | Share`.

## Remaining risk

No independent alternate preprocessing/engine strategy is wired yet, so a
confusable code remains review-required in production. Candidate ownership,
field ownership, bundle validation, and release auto-save gates remain
mandatory. Device corpus evidence is still required before the automatic-save
gates can be opened.

# Shared Compose spacing

Revision 1 · 16 December 2026 · Android UI

## Product intent

The user requested global tokenized spacing in multiples of four with nesting and logical grouping. The approved spacing packet addresses inconsistent label gaps, different card and loading insets and stacked padding around the Vault list. People scanning, adding, reviewing, editing and managing coupons should see which labels and actions belong together.

## Scope and observable behavior

Use one BrandSpacing scale across Compose. Keep strokes separate. Use 4 dp for label and value, 8 dp for related controls, 12 dp for sibling fields or cards, 16 dp for a surface inset, 20 dp for a screen gutter, 24 dp between sections and 32 dp between major groups. These defaults are assumptions for values left open by the user. Preserve intentional larger spaces on the grid. The parent owns separation between children. Do not repeat a screen gutter inside a group. Loading and populated tickets share an inset.

Preserve measured insets, accessibility sizing, touch bounds, typography, rendering geometry, motion, data, navigation, extraction and save behavior. This applies to light, dark, loading, populated, review and recovery states. No analytics or model changes.

## Evidence and risk

MEDIUM risk from wrapping, stacked padding and crowding. Check the spacing guard and self-tests, Java 17 unit tests, both debug builds, candidate invariants and whitespace. Independent emulator checks cover Vault, loading, recovery, Settings and forms in both themes, narrow widths and larger text. Inspect actual grouping, full offers and codes, and accessible actions. The companion postmortem is in docs/knowledge-base/dynamic-memory.md.

## Delivery

Local commit only in chetank2/coupontracker on codex/gemma-layout-performance from 3697546afc64fb780b19682c9a1085845010fe94. No publication, PR, merge, installation or branch cleanup authorized for this change. Revert the scoped commit to contain regressions. No material intake gaps remain.

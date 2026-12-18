# Android design system enforcement

The project owner requested a migration to shared design tokens after reviewing the design board, then reported that focus indicators missed the shapes of tickets, tabs, and other controls.

- Workflow. All Android screens and overlays in the audited design inventory, including the Vault, coupon forms, and model setup.
- Outcome. Shared semantic tokens supply visual choices for typography, color, spacing, dimensions, shapes, elevation, and interaction states. Controls preserve their behavior. Focus follows the visible outline of each interactive control, including ticket notches and the used stub.
- Risk. Medium because multiple screens share the affected controls.
- Scope. Compose design system, UI styling and component migration, matching Android visual resources, and a static ownership check. Functional camera, chart, image, and crop geometry may remain with their owners where computed from data or platform bounds.
- Acceptance. Verify the ownership check, unit tests, debug build, and diff check. Inspect light and dark styling and focused, pressed, and disabled controls. For the focus issue, cover a pill control, an ordinary rounded control, an active ticket, and a used ticket. Report visual and device verification separately from source and build evidence.
- Boundaries. Preserve navigation, extraction, validation, persistence, and save behavior. Preserve the later coupon form behavior present on the branch.
- Evidence. Design review board and source inventory at base `2f9f3966e`. The implementation base `101749b24` includes later coupon form changes.
- Release target. Local commit on `codex/design-system-enforcement`, based on `codex/gemma-layout-performance` at `101749b24`, in `chetank2/coupontracker`.
- Rollback. Revert the task commit. No schema or data migration is involved.
- Publication and merge. Neither requested for this task. Preserve the branch.

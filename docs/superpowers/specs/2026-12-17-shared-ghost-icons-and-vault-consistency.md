# Shared source preview, ghost icons and Vault consistency

The owner reviewed the installed Adidas Details screen and identified differences between Details, the saving screen and the Vault. Their follow-up explicitly requests ghost icon-only buttons throughout the app in place of filled icon backgrounds.

- Outcome. Details puts the matched original screenshot on the same Vault ticket using the shared saving-screen preview. The saved image is a fallback. The lower ticket uses a black, contrast-safe code surface with an unlabeled code and a ghost Copy icon. The alarm stays in the header.
- Workflow. Saved Coupon Details and the Vault Active, In queue and History views, plus icon-only actions across the app.
- Acceptance. Both themes share transparent resting and disabled icon backgrounds with visible focus and appropriate icon contrast. Preserve the hit area and accessibility names. Render the Vault offer, section headings and common padding with the same roles across lists. Verify long and varied offers and image fitting. Keep the original screenshot view-only and sharing restricted to the saved coupon image.
- Boundaries. Text actions, captured image contents, automatic save, extraction, data, reminder policy, and navigation semantics remain as before. A missing code is never copyable. Do not embed an external reference or coupon data.
- Risk. Medium. A shared interaction component and multiple visual surfaces are affected.
- Target. Tested local commit on `codex/design-system-enforcement` based on `22720c904068be5c8a856b738355991237f0baad`.
- Rollback. Revert the local UI commit. No migration is required.

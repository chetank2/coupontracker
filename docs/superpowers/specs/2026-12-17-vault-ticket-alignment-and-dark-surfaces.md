# Vault ticket alignment and dark surfaces

The owner approved three changes after reviewing the physical Moto G82 captures. Short and long offers should start at the same inset, every Queue record should use the shared ticket, and dark tickets should be easier to distinguish from the Vault.

- Workflow. Active, In queue and History in the Vault. Compare all three tabs in both themes on the physical phone.
- Outcome. Ticket headers align at the top while content can still wrap. All Queue states share the existing cutouts and perforation geometry. Dark Active and Queue tickets use #363636 and dark History tickets use #303030 against the unchanged #141414 canvas. Keep the existing Light colors and black Details code band.
- Acceptance. Confirm equal insets on short and long offers, the same silhouette for review, recovery and processing cards, unchanged action availability, exact dark colors on the phone, legible status and secondary text, and no visual regressions in the whole-code or original-image Details layout.
- Boundaries. Preserve extraction, saves, coupon data, queue state transitions and callbacks, reminder behavior, and in-place app data. No emulator or remote publication.
- Risk. Medium because the shared ticket and physical update affect existing coupons.
- Target. A checked local commit on codex/design-system-enforcement from 0e91e5ae10b74890c8461f3497f6588269811e1b, installed in place on the authorized Moto G82 with six screenshots and the original theme restored.
- Rollback. Revert the local UI commit. Preserve device data and signing identity for any later rollback.

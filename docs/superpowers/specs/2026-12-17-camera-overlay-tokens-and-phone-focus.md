# Camera overlay tokens and phone focus review

The owner requested the remaining hardcoded visual tokens be centralized, followed by a physical phone install and focus screenshots in both themes. The starting revision is `9f4cc7258c1c4890d403163376e2e36853c04060` on `codex/design-system-enforcement`.

- Problem. The Smart Capture guidance still supplies local motion and overlay values. The existing token guard does not cover several kinds of motion and pixel conversion.
- Outcome. Camera guidance and measured overlay styling consume shared roles. A broader guard detects comparable token bypasses. Capture timing, navigation, extraction, storage, and visual behavior are preserved.
- Workflow. All audited renderers, especially Smart Capture, the Vault tabs and buttons, and extracting, active, expired, and used coupons.
- Acceptance. Recheck visual token ownership, unit tests, both debug builds, and whitespace. Install on the owner’s authorized physical phone only, as an in-place update without clearing or downgrading. Capture the actual Compose components with synthetic coupons in light and dark mode. The loading ticket remains passive and the selected queue control demonstrates focus.
- Risk. Medium. Shared visual tokens affect several screens. Device installation may update persisted app state, so use the matching signing identity and verified physical device with an ordinary replacement install.
- Boundaries. No emulator, remote publication, app data reset, or unrelated phone operations. Preserve coupon data, user profile isolation, and business callbacks.
- Release target. Local commit on `codex/design-system-enforcement`; physical debug installation and screenshots after host checks.
- Rollback. Revert the scoped code change. Preserve phone data and record the installed build and exact evidence. Any device rollback that risks data requires separate authorization.

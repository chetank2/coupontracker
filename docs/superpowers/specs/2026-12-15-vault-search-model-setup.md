# Vault search and optional model setup

Revision 1 · December 15, 2026 · Product owner — CouponTracker team

## Goal and evidence

The user requested an app-wide state audit, a header search icon that opens a search page, and clearer guidance while adding a model. The existing Vault already owns a full-screen search mode. It repeats the search control in a separate row and treats every empty search as a filter failure. The optional text and image model panels can leave a cancelled picker silent and show technical errors or ambiguous readiness.

The product review used Inspicado examples from 1Password, Dropbox and Apple Music. Apply focused search with Back and Clear, a short explanation for each empty state and one useful next action for recoverable failures. Keep native Android controls, DM Sans and the existing light and dark palettes.

## Scope and acceptance

- Put a labeled 48 dp Search button in the Vault header. Keep Settings and expose Filters on Active and History even with no coupons. Preserve the lifecycle tabs, queue actions and ticket presentation.
- Keep search in Home. Focus the query on entry. Search Active from Queue and History from History. Close the sheet first on Back. Returning from Details retains the search. Clearing the query leaves filters and sort intact. Exiting search restores the origin. Show different recovery for empty scopes, queries with no results and filters with no matches.
- Explain that OCR works without optional models. Separate text suggestions from image verification. Distinguish installed and selected text models, and installed, unchecked, checking, ready, disabled and unavailable image verification. Show measured progress when provided, neutral cancellation and safe recovery for invalid input, unavailable Files or browser, failed transfer, compatibility and device errors. Handle unavailable browser launches both in settings and in the license dialog. Keep existing license and health checks. Preserve the previous choice if an attempted replacement fails.
- No changes to navigation registration, extraction authority, downloads, storage, permissions, model selection policy or license handling. Do not surface raw exceptions or file URIs. Audit the other screens and dialogs in the [state inventory](../../knowledge-base/ui-state-matrix.md). Record gaps for separate work.
- Check the state mapping, production Compose controls with synthetic callbacks, both themes and 1.6× type. Verify search scope, Back, Clear, filters, model setup and recovery. Run Java 17 debug unit tests, app and test assemblies and diff checks. Independent Tester verifies the exact commit and phone screenshots. Synthetic callbacks do not establish that a particular model works.

## Delivery

MEDIUM risk because Home and settings are shared entry points. The Developer owns these presentation changes, the audit and regression coverage. Work locally in chetank2/coupontracker on origin branch codex/vault-ticket-states from 7b9c71c6f9e7976c578724e0543770d077c11bfc. No publication, PR, CI, merge, release or cleanup is authorized. Preserve branches and revert only this scoped commit if authorized. No material intake gaps.

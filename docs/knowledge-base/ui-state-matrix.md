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

## Android screen inventory, December 15, 2026

This is a source audit of the 25 destinations in [AppNavigation.kt](../../app/src/main/kotlin/com/example/coupontracker/ui/navigation/AppNavigation.kt), their Compose screens and MainActivity entry points. An unlinked route has a registration but no incoming call found in this flow. The search and model changes are scoped by the [product brief](../superpowers/specs/2026-12-15-vault-search-model-setup.md). Other gaps below remain open. This inventory does not establish device coverage.

| Destination | Entry, empty or working state | Failure, recovery or gap |
|---|---|---|
| Onboarding | First-run steps with Skip, Back and Next | Finish records completion and opens Home. No collection to empty. |
| Home | Active, Queue and History each explain an empty list. Live jobs show progress. | Open actionable work or retry failures. Initial collection can resemble an empty list. Dismissing the image picker returns without a notice. |
| CouponDetail | Loading indicator, saved ticket, image and cleanup status | **Gap** — a missing or deleted record can leave the indicator spinning. CouponDetailScreen uses the same null branch for loading and absence. Offer Back to Vault when lookup completes without a record. |
| CouponEdit | Load the requested record in CouponFormScreen | A missing record blocks Save and shows an error. |
| Scanner | Single shared image or camera, permission prompt and progress | Error feedback and repair options. Camera binding failure uses a transient toast. |
| SmartCapture | Unlinked. Permission prompt, manual entry and progress | Snackbar feedback. Can open the QR scanner or unified camera. |
| SmartCamera | Home camera, permission and camera readiness | **Gap** — SmartCameraScreen has an empty capture error callback and logs binding failures. Offer Retry and a file alternative. |
| BatchScanner | Multiple shares or intake batch. Choose images, PDF or camera. Progress and results by item or session. | Warnings and fallback for failed items. Picker dismissal stays on screen. Permission denial lacks persistent retry. |
| QRScanner | Reached from the unlinked SmartCapture route. Permission and processing states. | Save toast. Scan or binding failures can remain in logs. |
| ManualEntry | Blank coupon form with Back and saving feedback | Store validation and save feedback allow correction. |
| ManualEntryWithCode | Shared text or code initializes the same form | URL processing and the manual form’s validation and save feedback. |
| CandidateForm | Unlinked compatibility route for a specific session item | Uses the candidate form’s loading and recovery states. |
| CandidateSession | Queue or shared intake. Reading and resumable correction. | Save errors and manual fallback when no draft can open. |
| UserCrop | Compatibility alias resumes CouponFormScreen for a session | Shares session recovery. This route does not open the standalone UserCropScreen. |
| Settings | Shared SettingsViewModel with theme, notifications and tools | Permission result controls the notification toggle. |
| PrivacyAndData | Static data summaries and link to privacy policy | Back and policy navigation. No asynchronous list. |
| OfflineReaderSettings | OCR works without optional models. Separate text and Gemma setup, progress and device checks. | See model states below. Actual compatibility still requires the phone check. |
| BackupSettings | Export and restore pickers, working state and completion toast | Failure toast. Dismissal is silent and an unavailable provider lacks a fallback. |
| AdvancedSettings | Cleanup progress and diagnostics | Completion or error toast. |
| PrivacyPolicy | Initially blank while the bundled policy loads | Missing content has a fallback. External browser launch, when configured, lacks an unavailable-browser branch. |
| Analytics | Loading, empty counts, times and recent activity | **Gap** — AnalyticsScreen runs sequential loads without an error state or retry. A failed load can leave the screen busy. |
| UnifiedUpload | Unlinked. Single, multiple and PDF choices with progress | Inline errors. Picker dismissal is silent. |
| UnifiedCamera | Batch camera with permission and capture count | Failure toast and return to capture. |
| CouponForm | Gallery or camera reading, incomplete fields, manual correction or saved coupon | Field errors support correction. No eligible draft can fall back to blank entry. |
| ExtractionDashboard | Initial loading, refresh and optimization | Unavailable state with retry and operation feedback. |

### Search, setup and modal states

- **Vault search** stays in Home. Open from Active or Queue to search Active. History searches History. No coupons in scope offers a return to the Vault. Clear a failed query separately from clearing filters. The filter and sort sheet closes before search. Returning from Details keeps the query, and leaving search restores the originating tab.
- **Text model** distinguishes absent, installed and selected. Choose a supported file or a public link. Copy and compatibility progress expose Cancel. Dismissal or cancellation is neutral. Link, checksum, file, space and phone-check failures explain a correction. An unknown failure offers retry or a different file. Removal requires confirmation.
- **Gemma Vision** separates missing, importing, installed without a check, checking, failed, incompatible, recovery required, unavailable and ready with verification on or off. Retry Check or remove and import another file as appropriate. Removal is direct. Import progress uses the manager’s reported value when available.
- **Files and license dialog** handle unavailable launchers and dismissal. A blocked model page offers retry in both settings and the terms dialog. Opening a page never accepts the license. Acceptance and secure storage remain separate prerequisites for the gated download.
- **Other overlays** include Home capture choices, mark-used and delete confirmation, date and missing-code dialogs, image preview, extraction feedback and repair. Cancellation returns to the owning screen. No active call site surfaced for DataSafetyDialog, PasswordDialog or UnifiedCaptureBottomSheet.
- **External entry** still has a gap when MainActivity cannot deliver shared content and only logs the failure. Surface a retry or manual alternative before the upload flow starts.

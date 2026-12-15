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

This is a source audit of the 25 destinations in [AppNavigation.kt](../../app/src/main/kotlin/com/example/coupontracker/ui/navigation/AppNavigation.kt), their Compose screens and MainActivity entry points. An unlinked route has a registration but no incoming call found in this flow. The [search and model brief](../superpowers/specs/2026-12-15-vault-search-model-setup.md) and [recovery brief](../superpowers/specs/2026-12-15-screen-state-recovery.md) describe the changes. The table covers the current presentation, including the previously silent and transient failures. This inventory does not establish device coverage.

| Destination | Entry, empty or working state | Failure, recovery or gap |
|---|---|---|
| Onboarding | First-run steps with Skip, Back and Next | Finish records completion and opens Home. No collection to empty. |
| Home | Wait for both the first saved collection and Queue observation. Active, Queue and History distinguish empty data and filtered results. Live Queue tickets show field placeholders and one polite status. Checking draft availability stays static until the actions are known. | Retry failed reads without repeating startup reconciliation. A cancelled gallery choice leaves coupons intact. If Files cannot open, retry or use Camera or Manual entry. |
| CouponDetail | Observe the requested visible ID. A loaded record shows the ticket, image and cleanup status. | A missing, hidden or deleted coupon offers Go back. A failed lookup offers Try again. Unavailable records have no edit, share, usage or delete controls. |
| CouponEdit | Load the requested record in CouponFormScreen | A missing record blocks Save and shows an error. |
| Scanner | Single shared image or capture. Pending delivery and scanning have separate progress. | A failed shared image offers another choice even without a preview. A dismissed or blocked picker and camera failure leave the scanner available. |
| SmartCapture | Unlinked. Smart detection, permission prompt and quick mode controls. | Allow access, open settings, enter manually or retry camera. Manual entry, a mode change and Back invalidate outstanding camera callbacks before navigation. |
| SmartCamera | Home camera, permission prompt, readiness indicator and capture. | Recover from denied access, preview or capture failure with settings, a fresh camera attempt or Gallery. The shutter becomes available after binding. A new preview owns fresh readiness data and cancels prior crop and text collection jobs. |
| BatchScanner | Shared or selected images, PDF and camera. Shows file problems, OCR fallback, scan progress, accepted sessions and results. | File cancellation and inaccessible metadata preserve the prior selection. Choose again opens a fresh picker. Camera denial offers settings. Partial intake reports skipped files. Save All waits for completion. An uncertain write asks the user to check the Vault and provides no replay. |
| QRScanner | Only reached from unlinked SmartCapture. Permission, preview and processing states. | Retry the camera after binding or decode errors. After processing or saving starts, failure or lost input offers Back and a Vault check. No save retry. |
| ManualEntry | Blank coupon form with Back and saving feedback | Store validation and save feedback allow correction. |
| ManualEntryWithCode | Shared text or code initializes the same form | URL processing and the manual form’s validation and save feedback. |
| CandidateForm | Unlinked compatibility route for a specific session item | Uses the candidate form’s loading and recovery states. |
| CandidateSession | Queue or shared intake. Reading and resumable correction. | Save errors and manual fallback when no draft can open. |
| UserCrop | Compatibility alias resumes CouponFormScreen for a session | Shares session recovery. This route does not open the standalone UserCropScreen. |
| Settings | Shared SettingsViewModel with theme, notifications and tools. | A denied notification grant keeps reminders off and offers another request or phone settings. |
| PrivacyAndData | Static data summaries and link to privacy policy | Back and policy navigation. No asynchronous list. |
| OfflineReaderSettings | OCR works without optional models. Separate text and Gemma setup, progress and device checks. | See model states below. Actual compatibility still requires the phone check. |
| BackupSettings | File selection, neutral dismissal, busy and persistent completion states. | Retry an unavailable picker. An operation failure suggests file and storage checks. Only a new selection can start restore. The page warns that importing replaces saved coupons. |
| AdvancedSettings | Diagnostics links and cleanup progress. | Show duplicate count, no duplicates, cleared metadata or failure inline. Avoid starting another cleanup while busy. |
| PrivacyPolicy | Named loading state until the bundled text is available. | Missing or blank policy text offers retry. A blocked external browser retains the local page and offers another launch. |
| Analytics | Publish event counts, processing times and recent activity together. Genuine empty reads use section-specific explanations. | If a read fails, data is incomplete or an event is malformed, retry the readings as a set. Retrying does not repeat Clear. |
| UnifiedUpload | Unlinked. Single, multiple and PDF choices with progress. | Dismissal is neutral. Blocked Files offers retry or another choice. Upload failures use safe inline guidance. |
| UnifiedCamera | Batch camera with permission, shutter and image count. | Retry a failed preview or photo. Wait for a nonempty prepared batch before navigating. Failed preparation keeps the selected photos for an explicit new attempt. |
| CouponForm | Active reading shows the same ticket as Queue. At the foreground deadline, stop the sweep and show how to return via the Vault. Manual correction and saved coupons have no sweep. | Field errors support correction. No eligible draft can fall back to blank entry. |
| ExtractionDashboard | Initial loading, refresh and optimization | Unavailable state with retry and operation feedback. |

### Extraction animation

Only live Queue sessions and an upload actively reading on screen run the field highlight. Pausing the screen or setting the animator scale to zero leaves a static ticket. Its five masks have no text, actions or accessibility announcements. The visible status remains available. Open and Retry depend on the persisted session and editable drafts. A foreground timeout leaves any ongoing work and its Queue status intact.

### Search, setup and modal states

- **Vault search** stays in Home. Open from Active or Queue to search Active. History searches History. No coupons in scope offers a return to the Vault. Clear a failed query separately from clearing filters. The filter and sort sheet closes before search. Returning from Details keeps the query, and leaving search restores the originating tab.
- **Text model** distinguishes absent, installed and selected. Choose a supported file or a public link. Copy and compatibility progress expose Cancel. Dismissal or cancellation is neutral. Link, checksum, file, space and phone-check failures explain a correction. An unknown failure offers retry or a different file. Removal requires confirmation.
- **Gemma Vision** separates missing, importing, installed without a check, checking, failed, incompatible, recovery required, unavailable and ready with verification on or off. Retry Check or remove and import another file as appropriate. Removal is direct. Import progress uses the manager’s reported value when available.
- **Files and license dialog** handle unavailable launchers and dismissal. A blocked model page offers retry in both settings and the terms dialog. Opening a page never accepts the license. Acceptance and secure storage remain separate prerequisites for the gated download.
- **Other overlays** include Home capture choices, mark-used and delete confirmation, date and missing-code dialogs, image preview, extraction feedback and repair. Cancellation returns to the owning screen. No active call site surfaced for DataSafetyDialog, PasswordDialog or UnifiedCaptureBottomSheet.
- **External entry** uses a dismissible failure dialog with instructions to share again or enter manually. An empty single or multiple share shows the same dialog. A normal launch stays silent. MainActivity remembers only whether the delivery was a share while waiting for its owner. The notice has no replay action. The existing external owner continues to handle Android deliveries. Shared media can reach the scanner even after staging fails. Scanner and Batch scanner distinguish unreadable files, partial availability and a batch already received. A completed batch is never claimed by the notice.
- **Capture recovery** shares one binding owner per preview. Camera availability is checked when returning from Settings. Denial offers another request, Settings and a route-specific alternative. A delayed photo, crop result, original-image fallback or failure from an earlier preview is ignored. Retrying a camera cannot itself start a capture, process a share or write a coupon.
- **Verification limits** include hardware binding, Android provider behavior and runtime failures that lower layers convert to ordinary empty data. The UI can detect exceptions and inconsistent analytics results, but cannot distinguish a complete upstream fallback to empty from a genuinely unused app.

### Vault startup verification

The header can appear before the first Vault reading resolves. Verify the real MainActivity with onboarding already complete in the isolated QA package. Wait for the selected Active tab, Queue, History and either the empty state or a visible ticket. Repeat after recreation and relaunch. Open a missing coupon ID and check for Coupon unavailable and Go back with no editing, menu or usage controls. Returning must resolve the Vault again. Check installed startup separately because instrumentation uses the Hilt test application.

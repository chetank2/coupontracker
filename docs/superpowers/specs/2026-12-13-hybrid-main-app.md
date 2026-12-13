# Hybrid extraction in Android review

Revision 1, 13 December 2026. Owner: Android extraction. The user requested
integration of the five-screen hybrid prototype into the main app. The
orchestrator accepted the Planner handoff for local integration.

## User story and scope

Gallery and Share currently invoke different layout and field readers from
the verified prototype. A user importing a screenshot should see the
crop and its fields in the existing editable Android review form. Only
explicit confirmation may create a Coupon. Keep the durable processing
session, ownership, WorkManager, review, repository and Details flow.
Use the measured, closed crop at original resolution, crop-local OCR and
bounded rereads from 453736cbf11c4d4acf30aaec2fe44451b4ff4117. Use the app's
own Gemma service for uncertain roles. Model pointers can suggest only
existing OCR evidence for review. Unavailable or invalid suggestions leave
review editable. Unsafe or partial crops cannot authorize a save. Keep code
absence explicit and resolve relative expiry only using accepted capture
metadata. No new database schema, automatic rollout, model installation,
manual-entry redesign, separate writer or other corpus run.

## Proof and release

Verify focused ownership, field, model and failure controls, Android unit
tests, invariants, debug and test APKs. Have independent QA exercise only
the same five reference inputs in isolated Android storage. Check the
measured crop, accepted evidence, review fields, zero writes before
confirmation, explicit absence on the no-code case, guarded save, Room
readback, replay and preservation of edits. Distinguish scripted review
from human testing and model doubles from native inference.

Risk is high because ownership, native inference and persisted Coupon values
intersect. Limit to the existing review rollout. Revert this change to restore
the previous readers. No material intake gaps. Unavailable capture time
continues to mean no calculated relative date.

CouponTracker local debug target on codex/hybrid-main-app, starting from
claude/review-pilot-android at 310fdc7d048776e2037be944e8c713f17f022972.
No remote operation, publication, PR, CI, merge, post-merge or cleanup
authorized. External policy unknown. Preserve the branch.

### Amendment 1
Reserve a single session/revision field request only for an active review
candidate after checking for any prior layout reservation in the claim
transaction. No retries or stale-owner reuse. Record closure coordinates
for provenance, retaining typed ownership and accepted boundary checks.

### Amendment 2
Restore the Android foreground modal test's missing input pair unchanged from
0a7c7c839. The JPEG is blob fcd45063eb4caba52e63385ffbabed9d7d8277cc
and the annotation is blob 20765c3e2fb8cfef2f1d0583a8962a9bb646c94f.
Keep the original test assertions. This pair is independent of the five
private review fixtures, which are never packaged or committed.

### Test setup addendum
The isolated Android harness must first initialize WorkManager with the
Hilt worker factory. Resolve the review use case and repository through
providers only after that initialization. Keep all fixture digests, input
counts, ownership checks, expected fields, save and replay checks unchanged.

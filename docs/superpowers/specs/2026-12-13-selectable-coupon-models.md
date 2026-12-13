# Selectable coupon models, revision 5

The CouponTracker Android team owns this December 13, 2026 change. The user
requested downloading an LLM that their phone supports and using it to
extract coupons. The accepted planner packet limits this release to the
installed MediaPipe runtime. Settings and the hybrid adapter previously
assumed one fixed Gemma model.

## Experience and boundaries

A user can open Settings, choose a compatible MediaPipe text model via Files
or a public HTTPS link, watch progress, cancel, and see whether their phone
can label synthetic coupon lines. Keep Gemma Vision separately available.
Provide a switch back and removal of the custom slot. Report download, space,
integrity, compatibility and inference failures without exposing user URLs.
The user is responsible for choosing a trusted source and complying with
its terms. Downloads never send coupon data. No arbitrary model code, GGUF
engine, new Room schema or new save paths.

Risk is high because large files compete for storage and the native model
loader can fail or hang. Check HTTPS hosts on every hop, size and optional
SHA-256. Activate the private immutable file only after two successful
bounded inferences with shuffled synthetic choices in the dedicated process.
Installation failure preserves the prior choice. The model can point to OCR lines from a single eligible
Gallery or Share crop for user review. Deterministic values stay locked.
No text model may assign visual ownership, independently confirm code
absence, create a value, or trigger a save. Missing or malformed model
results retain the existing review path.

## Revision 2 — compact single-field response

On a custom text model, offer numbered, escaped OCR lines for a single
uncertain field. Require one canonical number at completion or a clean line
ending. Zero abstains. Reject malformed and out-of-range replies. Test the
same protocol with both orderings before activation. Bound the stream and
cancel invalid responses. Keep strict JSON for the existing vision
provider. Allow one inference per real crop.

## Revision 3 — reusable field harness

CouponFieldHarness owns crop eligibility, prompt and response budgets, OCR
line ordering, strict decoding and mapping back to original indices. Each
provider receives a request with an explicit response format and prompt.
The selected text provider supports one numbered choice for the first
uncertain field (store, offer, expiry, code in that order). Other fields
stay in review. The Gemma Vision provider keeps multi-field JSON. The
private text service rejects unsupported formats before opening a model.
No provider can change admission or write a coupon.

## Revision 4 — each uncertain field on each eligible coupon

The user requested multi-field and multi-coupon suggestions for Gallery and
Share. This replaces the single-field cap in revisions 2 and 3 and the
session-wide field reservation in Amendment 1 of 2026-12-13-hybrid-main-app.md.
The layout reservation, crop checks, deterministic field locks, review-only
mode and save policy stay unchanged. This is a high-risk expansion of on-device
work, scoped to local debug on codex/hybrid-main-app at e77e820985745cca64b130212c283003026bbe00.

Reserve one batch per active verified crop and revision under the verification
owner. A prior layout request, legacy session reservation or spent crop
reservation blocks the batch even after a crash. Text providers may choose
one line per uncertain field in order, once each. JSON providers keep a
single multi-field reply. Share the existing field response budget across
the crop. Withhold conflicting choices. Missing or invalid replies leave
the affected field editable. Discard stale suggestions. Never copy evidence
across crops or let suggestions authorize writes.

Verify sibling independence, multiple fields, failures and lease replay in
focused tests. Measure five real screenshots on a disposable emulator,
reporting suggestions, locked readings, refused crops and zero Coupon writes.
Keep real coverage distinct from controlled sibling tests. No phone, provider
tuning, automatic save, admission changes or new schema. Revert this commit
to restore the earlier limits while retaining session history.

## Revision 5 — disputed offer prices

A provider could select a line whose amount the parser had already vetoed.
In Gallery and Share, withhold raw disputed offers from both providers.
For a trusted, owned coupon only, require matching surrounding tokens,
a distinct currency mark that beats digit, letter and currency alternatives,
and matching digit rereads at two scales for every disputed price. Show
the entire corroborated offer as a suggestion requiring confirmation.
Retain raw spans and leave the offer blank if any price lacks proof.

An independently corroborated merchant caption can establish identity
when it matches the logo and headline, with matching positioned OCR
and ordered controls. Keep all boundary, eligibility and save gates.
No model, UI, automatic-save or persistence schema changes.

High risk due to incorrect price suggestions. Target local debug only on
codex/hybrid-main-app at 4fbb3643c. Run focused controls and the same
five real screenshots on a disposable emulator. Report exact suggestions,
withheld fields and zero writes separately. Revert this change to roll
back. No publication or merge is authorized.

## Acceptance and delivery (revisions 1–3)

Test download rejection, interrupted replacement, restart, switching,
bounded remote admission, wrong IDs, unsupported crops and zero writes.
Run candidate invariants, Java 17 unit tests and Android builds. Device
proof requires a genuine compatible model, probe, uncertain-field case
and switch back. No new telemetry. Roll back by returning to Gemma or
reverting this change.

Target local debug on codex/hybrid-main-app at
1eeab1f7f38c915d4a55e516c20657d161a94e5f, origin chetank2/coupontracker.
Publication and merge are unauthorized. Preserve branches. Before any
future draft PR confirm base branch, live CI, owners, review requirements,
merge method and separate permissions per docs/agents/github-delivery-contract.md.
The orchestrator owns verification of any eventual merged tree and CI.

# Selectable coupon models, revision 3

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

## Acceptance and delivery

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

# Compact Gemma layout recovery

The 41-original Moto G82 baseline captured 33 fresh sessions. Sixteen hit the
150-second layout deadline; 15 of those 16 were rough-seed requests. The
native logs show the request was admitted and reached response generation.
Even completed rough requests used 118–180 tokens in sampled runs. Layout
was asking Gemma to generate IDs, roles and confidence that the pixel
refiner did not consume.

The rough request now returns up to eight four-integer percentage boxes.
Parsing still rejects unknown keys, invalid ranges, duplicate boxes and
near-full-image boxes. The boxes only seed the existing original-pixel
refiner; none can authorize a crop or field. This reduces generated schema
work without extending the deadline, adding retries or changing field
validation. It does not by itself guarantee native generation finishes.

The baseline also included a positively measured product-art rectangle in
Zanducare that overlapped an unresolved region. Crop isolation correctly
blocked it. Layout now uses the same isolation geometry as crop creation:
an uncorroborated overlapping proposal cannot exhaust the one layout request
on classification alone. Existing coupon-role or foreground evidence still
allows modal adjudication. Failed isolation continues to require review.

Candidate v4 gives unresolved old sessions a fresh layout path when shared
again. Completed sessions with existing saved coupons remain reusable
across pipeline versions in the same mode. No database schema, crop ownership
proof or automatic save gate changes.

Regression coverage exercises the compact parser and budget, pixel
refinement, recovery routing for an overlapping region, and saved screenshot
replay across pipeline versions. The comparison must separate fresh runtime
from completed sessions that production deduplication reuses. Phone timeout
and crop recovery rates require a new run of the 41 originals.

## Targeted layout and crop-field passes

Candidate v5 uses OCR offer and redemption rows to limit a second pixel
search when the first pass has no corroborated measured proposal. The
new search uses the same four-sided closure proof, and Gemma can classify
a resulting measured proposal. An overlapping, unmeasured and unresolved
hypothesis can be superseded only when it shares the new enclosure's OCR
evidence. Real clipped cards and independently measured neighbors retain
their exclusion role. Rough replies now retain valid hints alongside
duplicate or unusable geometric hints, and schema errors identify the
failed check without recording raw model text.

On the Moto G82, the new search measured a PokerBaazi proposal, but Gemma
rejected the classification response framing. The Fastrack and Zanducare
searches reached the relevant text yet found only internal rectangles.
IKEA retained its crop. The phone disconnected during the last Times
Prime check. Four paired fresh cases therefore show no increase in
matching crops. The exact layout APK and its evidence were retained so
the last session can be collected before installing the field build.

Candidate v6 changes crop OCR only. The old word merger used a vertical
band as token identity, so independent readings could replace a neighbor
and duplicate a word. Crop extraction now preserves the primary word
boxes and uses the second reader to fill uncovered boxes. It also permits
one focused, independent word read when a secondary page reading is
provably shorter at the same location. The whole exact code must agree.
Overlapping geometry or a matching prefix alone cannot confirm a code.
The field comparison requires five fresh phone sessions.

## Candidate v7 layout recovery and crop admission

In the 79-screen candidate-v6 phone run, all 43 empty layout
outcomes followed rough recovery. Each response supplied one seed,
and pixel measurement rejected it. Rejection coordinates clustered
around the literal box from the prompt across unrelated layouts.
This is consistent with copying the example. The raw model responses
were not retained.

The rough and measured prompts now describe their schemas without
example decisions. Rough recovery retains the original candidates
and exclusions and reuses the existing fusion and repeated-grid
proof for new measurements. Bounded OCR words are reconstructed
inside each region before assessing its commercial role.

The two non-coupon false positives and two clipped false positives
reached layout adjudication as measured rectangles. Gemma labeled
them as coupons even though their local OCR lacked either an offer
or its redemption area. Newly admitted measured regions now need a
complete visual role and local evidence for both. An expiry alone
does not establish redemption. Modal refinement checks completeness
against the same viewport before changing a validated boundary.

These changes do not confer ownership on rough seeds or OCR bounds.
The model asset manifest stays in stub mode and phone testing uses
review-only processing.

The debug APK and full unit suite passed. The Moto rerun resumed
after the USB interruption and settled all 79 inputs, with 77 fresh
sessions and two reused sessions. Complete crops fell from 24/144 to
4/144. Comparing annotation IDs, v7 lost 20 matches and recovered
none. The two clipped regions and two non-coupon screens that had
produced owned crops produced none in v7. Their Gemma requests failed
or timed out, so they provide evidence of safe abstention.

Empty layout diagnostics fell from 43 to one. Fresh v7 instead had
51 generation failures, nine malformed results, and 16 timeouts.
Recorded generation codes identified 33 output-limit failures and
18 framing failures. The only two layout results reported as
successful with a result came from reused sessions. Two fresh crops
were retained from measured proposals despite a failed layout request.
The change failed the crop-retention goal. The complete before and
after snapshots of the eight saved Coupon rows matched. The detector
remains disabled. The per-case comparison is in
`/private/tmp/ct-gemma-v7-corpus.fHhJmT/comparison.json`.

## Candidate v8 focused layout check

All 20 lost v6 crop IDs were on the measured-classification route
in v7. The measured request now supplies its actual proposal IDs in
an explicit JSON template with unfilled decision values. It keeps
the strict typed parser and local offer and redemption check. Rough
recovery supplies the empty JSON envelope without example coordinates.

The streaming classifier now treats one or two leading backticks as
an unfinished fence while a request is still running. Final framing
still rejects an incomplete fence, surrounding prose, or another
object. MediaPipe 0.10.27 supplies the accumulated response in its
settled Future before delivering the last callback. The runtime
validates that response directly and enforces the output limit there,
without waiting for the separate callback or calling the tokenizer
inside it. The deadlines and token limits stay at their existing
values.

The Android debug build and unit suite passed. The focused Moto
plan covers the measured framing, output-limit and timeout cases
(originals 12 and 6, and overlay A), a rough-layout output-limit
case (Paytm grid 04), and the four previous false positives
(original 5, Amazon Pay grid 10, the form, and the file picker).
The sample can detect recurrence on those inputs. It does not
measure recovery of all 20 lost crops.

The detector-disabled APK ran all eight cases in fresh Moto
sessions. Measured layout succeeded on all seven requests, with no
output-limit, framing, or timeout errors in the sample. Paytm's
rough response was valid JSON with the wrong seed row type.
The IKEA crop `c12-surface-02` returned. Its subsequent field
response failed expiry-state validation. The Portronics neck fan
and overlay A crops remained unowned despite valid coupon layout
responses. One of the 14 annotated complete crops was retained,
compared with three in v6 and zero in v7 on these same inputs.
None of the ten labeled clips and neither non-coupon control
produced an owned crop. The eight saved Coupon rows matched the
pre-run snapshot. Per-case evidence is in
`/private/tmp/ct-gemma-v8-focused.Yf19Eb/comparison.json`.

## Candidate v9 rough seeds and local evidence

Paytm's valid JSON contained a seed row of the wrong type. The
request now shows the four-slot array with unfilled values and
states that each row is an array. The parser still rejects
non-array rows and checks the resulting coordinates.

The IKEA crop contains a single relative expiry signal in OCR.
For that case class, Gemma confirms expiry visibility with a
typed state. It supplies neither a date nor an OCR role binding.
Arbitration still requires explicit OCR role selection when the
candidate has unresolved field conflicts. OCR and screenshot
timestamp quality still govern any derived date.

The Portronics proposal included a neighboring clipped footer.
The existing redemption-envelope search now recognizes generic
priced and quantified benefits and starts after the preceding
action row. Only a measured closed enclosure can replace an
ambiguous parent that lacks corroboration. Duplicate redemption
actions on separate rows prevent the mixed parent from acquiring
ownership. Quantified benefits also support isolated foreground
offers such as overlay A. These changes introduce no merchant
or screenshot-specific branches.

The Moto rerun settled the same eight inputs in fresh v9 sessions.
Overlay A returned as an owned crop and IKEA retained its crop,
bringing complete matches from 1/14 to 2/14. The Portronics parent
remained ambiguous. Paytm supplied one valid rough seed, but
pixel measurement rejected the enclosure. The IKEA expiry schema
error cleared. Its field response failed OCR alias validation,
and overlay A still could not separate the offer and code roles.
No labeled clip or non-coupon control acquired crop ownership.
The detector remained disabled and all eight saved Coupon rows
matched the pre-run snapshot. Per-case evidence is in
`/private/tmp/ct-gemma-v9-focused.hfLXfE/comparison.json`.

## Candidate v10 measured gutter recovery and field rows

Paytm's OCR components joined text across the margins between
otherwise separate tiles. Portronics had a measured proposal
covering the full offer and a clipped footer from the preceding
card. A bounded fallback now uses the shared edge background to
find separated components and measures their actual edges on the
original image. The viewport and four-sided closure checks still
apply. A tile without a redemption control needs a measured row
and column peer and its own OCR discount. Gemma still adjudicates
its role before it can acquire ownership.

The field request gives priority to a resolved merchant and
spatial offer rows within the existing OCR alias budget. Unconfirmed
code has an UNKNOWN template. A separately confirmed code token
at the start of a later OCR row bounds the deterministic offer
block. The same token inside the offer row remains a conflict.
Exact field values still come from crop OCR. Unit checks cover
closed and viewport-clipped components and both code placements.

On the first eight-case pass, v10 measured the six Paytm tile
boundaries. Four contained corroborated OCR discounts, and
Gemma labeled those UNKNOWN under the redemption-area prompt.
Portronics' tighter measured box shared the offer and action rows
with the earlier, wider candidate, but differed slightly at a
side edge and remained blocked by overlap. Overlay A's field
verification succeeded. The complete Portronics clamp card also
returned, while its clipped neighbor stayed unowned. IKEA's
unconfirmed code led to a field schema error.

The v11 follow-up lets Gemma evaluate complete measured discount
tiles whose redemption opens after tapping. It replaces the
competing ambiguous wrapper only when the shared area contains
the independently corroborated offer and redemption rows. When
crop OCR has unresolved labeled code evidence, Gemma can judge
the other fields under a schema that excludes code. This keeps
the code in review and rejects any code injected into that reply.

Both passes used the same eight fresh Moto inputs. v11 owned
three of 14 labeled complete crops, up from two in v9. It
recovered the Portronics neck-fan crop at the expected ID,
kept IKEA and overlay A, and accepted overlay A's offer and
code as separate OCR-backed values. IKEA passed schema and
alias validation and reached code-unresolved review. Paytm still
measured six complete tile boundaries, but Gemma labeled all
four OCR-backed proposals UNKNOWN, so no Paytm crop was owned.
The Portronics clamp crop matched in v10 but did not repeat in
v11. Gemma returned a null confidence on the clamp and file
picker layouts, which the strict parser rejected.

Neither pass admitted a labeled clip or non-coupon control.
The detector stayed disabled and all eight saved Coupon rows
matched the pre-run snapshots. The final comparison is in
`/private/tmp/ct-gemma-v11-focused.Nl4uVB/comparison.json`.

## Candidate v12 measured crop verification

The measured-ID route now sends isolated views of the original pixels
for each eligible measured candidate. A separate screenshot map gives
Gemma the foreground, clipping, and overlap context. The verification
image uses the existing 512px image budget and consumes the same single
layout request. Rough seed generation continues to use a source image
with a reversible coordinate transform.

The labeled views are provisional. Known clips, non-coupons, mixed
regions, and regions with hard geometry rejections cannot enter this
route. Existing geometry and local corroboration still govern positive
ownership before the worker persists a crop. The measured bounds
survive a request timeout in review without authorizing extraction or
writes. Layout confidence is optional diagnostic metadata. The parser
still requires every requested ID once, with a role, completeness, and
foreground and modal decisions. Exact fields continue to come from
candidate-scoped evidence.

The regression tests inject a layout timeout after measured crops reach
the adjudicator, and replay omitted and null confidence alongside a
non-coupon response. They cover the software contract. Real-device crop
recall and false admissions require the same eight screenshots through
the on-device model. The detector stays disabled.

Java 17 debug assembly succeeded. The host suite passed 1,368 tests
with six skipped, including the injected timeout, exact crop-pixel
rendering, and confidence regressions. The pipeline invariant check
passed. All eight fixture hashes match v11. ADB reported no connected
device, so v12 has no phone result yet.

## Candidate v13 visible offer decisions and thin outlines

In the v12 phone run, Gemma accepted the IKEA and overlay crops and
returned an indeterminate role for the neck-fan card and four measured
deal tiles. Three other replies contained invalid role values. The old
role description required a redemption area or asked the model to infer
what happens on tap, even when the screenshot showed a complete offer
card. The revised layout contract uses a JSON boolean for the visible
offer role and null for uncertainty. It provides proposal IDs with local
offer evidence and asks about the card's edges separately. Crop approval
still requires a valid role, complete geometry, and local corroboration.

The rewards grid had four full card outlines, but center sampling
dropped the thin rails around their white interiors. Gutter component
sampling now preserves narrow outlines. The full-resolution four-side
closure test still governs their geometry. A measured grid can replace
an ambiguous overlapping proposal where both contain the same offer
evidence. Known clips and independently supported owners retain priority.

The Java 17 debug build, candidate pipeline invariants, and 1,370 host
tests passed, with six skipped. The compiled pixel measurement returned
four complete rewards cards and six complete deal tiles on the actual
fixtures, excluding their labeled bottom clips. Six fresh Moto cases
settled with four matching complete crops. Both Portronics crops
recovered. IKEA and the overlay retained their crops. All six layout
replies parsed, and the six labeled clips and two negative screens
produced zero owned crops. Three of the four measured rewards cards
reached extraction before the USB disconnect. Final rewards
verification and the deal-grid phone case are pending.

The resumed Moto run completed all eight fixtures with matching input
hashes. Complete crop matches rose from 2/14 to 11/14. The four
Paytm crops with local offer evidence and three Amazon Pay crops
matched. The remaining Amazon Pay card received a negative role, and
two Paytm cards lacked local offer corroboration. All eight layout
replies parsed. Gemma gave both non-coupon controls a positive role,
but neither passed the independent admission checks. No admitted crop
overlapped any of the ten labeled clips. The eight saved coupons
matched their pre-run checksum. Amazon Pay's three crops reached
review with invalid expiry replies. Paytm's four crops also reached
review with code-state or OCR alias conflicts. Evidence is in
`/private/tmp/ct-gemma-v13-focused.Gmsp6g/comparison.json`.

## Candidate v14 crop-local offer evidence and field visibility

The v13 rewards grid sent an additional unsupported rectangle alongside
four measured offer cards. The deal grid measured all six cards, but
only four had offer evidence in screenshot OCR. The layout request now
presents candidates in visual order and limits repeated-grid verification
to measured tiles with local offer evidence and other measured candidates
with redemption evidence. If screenshot OCR lacks an offer in a measured
grid cell, one OCR read of the cell can corroborate it. This read supplies
proposal evidence and cannot grant ownership or write coupon fields.

The crop field request previously asked Gemma to return a date state
or row IDs in the same property, and to assign shared row aliases in
separate arrays. It now requests boolean or null visibility for expiry
and printed code, with one mapping from each selected OCR row to a store
or offer role. Strict JSON rejects repeated keys and rows still resolve
against the request-local allowlist. Exact dates and redeem codes remain
grounded in crop OCR. An unresolved code remains in review, and an
explicit no-code statement still requires positive OCR evidence.

The v14 Moto run matched four of four Amazon Pay crops. Paytm
admitted five of six measured tiles before USB disconnected during
field extraction. The row-object reply caused repeated field schema
errors on the Moto, including IKEA and the overlay. Candidate v15
retains boolean visibility and uses the established store and offer
arrays. Duplicate references within a field are idempotent. A
cross-field reference is resolved only when local OCR independently
grounds one role, and ambiguous cross-role references still require
review. A measured cell can also use the existing independent OCR
engine to corroborate an offer. The final APK and Java 17 unit suite
built successfully. The v15 device rerun is pending a USB connection.

The v15 Moto run completed all eight screenshots with matching input
hashes. It matched 12 of 14 complete crops, including all four Amazon
Pay cards and five of six Paytm cards. The remaining Paytm card still
lacked corroborating offer OCR. The Portronics clamp regressed when
Gemma emitted the string FOREGROUND for a boolean layout key.
None of the ten labeled clips or two non-coupon controls produced an
admitted crop, and no admitted crop overlapped a labeled clip. The
eight saved coupons matched their pre-run checksum.

All 12 admitted crops required field review. Eight field replies
failed schema or OCR row validation. A Paytm field timeout blocked
the remaining three sibling requests pending recovery. The phone
run did not confirm the expiry, code state, or OCR row fixes. Evidence
is in `/private/tmp/ct-gemma-v15-focused.K0T8QV/comparison.json` and
`/private/tmp/ct-gemma-v15-focused.K0T8QV/field-audit.json`.

## Candidate v16 field response and layout flag handling

The v15 clamp reply used a string for foreground ranking. Modal
promotion now requires positive JSON booleans, while a malformed
ranking flag leaves a valid measured role and completeness decision
available to the existing ownership checks. The remaining measured
deal tile shows a printed discount that crop OCR missed. A bounded
enlarged read can supply corroboration before Gemma evaluates the
region. It confers no crop ownership on its own.

Some v15 field replies used the established code and expiry keys
with boolean or null values, which previously reached the enum-only
parser. The named contract now uses those keys with explicit visibility
values. Exact request-local aliases can be read in array or singleton
form, then pass the existing allowlist and disjointness checks.
The field prompt and image input are smaller to reduce inference
work within the existing deadline. A timed-out field and any siblings
behind the recovery gate retain their review-only outcomes.

Java 17 debug assembly, the pipeline invariant check, and 1,374 unit
tests passed, with six skipped. The Moto run matched all 14 complete
crops across the eight fixtures, including the previously missed deal
tile and clamp. No admitted crop overlapped any of the ten labeled
clips. Neither negative control produced an owned crop, and all
eight saved coupons matched their pre-run checksum.

All eight field replies that completed parsed without a schema
failure. They still required review for a missing required field,
an unresolved code, or a composite OCR alias. Crop OCR supplied the
IKEA expiry and overlay code, but the bundles still required review.
The first deal-grid field request timed out and the other five were
blocked pending recovery. Field verification therefore remains
unresolved. Evidence is in
`/private/tmp/ct-gemma-v16-focused.7Xmb80/comparison.json` and
`/private/tmp/ct-gemma-v16-focused.7Xmb80/field-audit.json`.

## Candidate v17 grounded field confirmation and bounded recovery

The v16 device run recovered all labeled crops. The field model still
returned missing or invalid OCR selections, including a joined alias
string. Where crop OCR already identifies the merchant or offer
unambiguously, the request now lets Gemma confirm those exact rows.
A positive confirmation requires a binding, and the selected rows
still pass the candidate-local allowlist and disjointness checks.
An alias list is accepted only when every component is a complete
alias. Exact values remain grounded in OCR.

A timed-out field request previously blocked all later crops in its
verification lane. A subsequent crop can now use the existing health
probe through one durable recovery lease for the layout revision.
The timed-out crop remains in review. The probe only runs when
the model is enabled and recovery is required. The lane deadline
accounts for at most one additional probe.

The v17 Java 17 debug build, pipeline invariant check, and 1,375 unit
tests passed, with six skipped. The Moto rerun completed all eight
fixtures with matching hashes. Paytm retained six crops and finished
all six field requests within the deadline. Three Paytm crops and
one Amazon Pay crop passed Gemma field verification. Their bundles
remained in review. Other replies still had invalid OCR aliases,
missing required fields, or unresolved code state. IKEA timed out
on its sole crop. The in-lane recovery lease was tested on the host
and was not exercised by a subsequent sibling on the Moto.

Complete crop matches fell from 14 to 13 because the clamp lost
boundary or ownership approval. Its measured bounds were unchanged
and both layout role responses parsed. This run did not record
per-proposal completeness and foreground decisions, so the exact
reason for the changed approval is unresolved. No admitted crop
overlapped any of the ten labeled clips, neither non-coupon control
produced an admitted crop, and all eight saved coupon records matched
their pre-run checksum. Evidence is in
`/private/tmp/ct-gemma-v17-focused.zeqTLd/comparison.json` and
`/private/tmp/ct-gemma-v17-focused.zeqTLd/field-audit.json`.

## Candidate v18 corroborated layout proposals and shorter field requests

The clamp had identical measured bounds and local offer and action
evidence in v16 and v17. Both requests also included the rectangle
above it, a clipped neighbor that showed a redeem control without
its offer. That rectangle could not pass admission, but it competed
for attention in the model input. When a measured and locally
corroborated proposal exists, the layout request now focuses on those
proposals. The other measured regions remain in layout state for
overlap and safety checks. Per-proposal completeness, foreground,
and modal decisions are recorded to distinguish later rejection
causes. The older run did not record those values.

Field prompts now use concise visibility questions. For unbound
roles the model can select numeric OCR row indices, which are
converted to aliases and checked against the same request allowlist.
When the required rows are already bound and code is bound or
explicitly deferred, only those exact rows are transmitted. This
reduces inference work while keeping the response evidence bounded
to what the model actually received. The existing timeout and
bounded recovery policy still applies.

## Candidate v19 measured closure disagreements

The v18 clamp reply explicitly classified the coupon as PARTIAL_BOTTOM,
which blocked its ownership. The four-edge policy, run on the original
pixels, independently classified the clamp as a full surface and the
neighboring clipped rectangle as unsupported. The pipeline now reruns
that check when Gemma agrees a region is a coupon but reports a clipped
top or bottom. Reconsideration requires a measured, isolated, interior
surface with local offer and redemption evidence. A pixel failure,
overlap, viewport-edge clip, or Gemma occlusion remains non-owning.

Field replies can return an exact OCR echo where an alias was requested.
The echo must resolve uniquely within the rows transmitted for that
crop before the same candidate ownership and semantic checks apply.
An ungrounded echo, cross-role selection, or ambiguous code stays in
review. The v18 IKEA request completed without a timeout and retained
its crop, but still required field review.

The v19 Java 17 build passed 1,377 host tests, with six skipped, and
the pipeline invariant check passed. The resumed v18 phone run
recorded the clamp edge veto and completed the IKEA field request.
Paytm's v18 layout request timed out. The Moto disappeared from USB
during Amazon Pay, leaving the v18 run incomplete and the v19
installation and eight-case verification pending.

The completed v19 phone run subsequently matched all eight source hashes and
retained all 14 expected crops. No owned crop overlapped any of the ten labeled
clips, both non-coupon controls had no owned crop, and none of the eight layout
or 14 field requests timed out. Field quality remained open: IKEA's crop OCR
accepted its merchant and expiry, but the Gemma store vote was negative.
Five Paytm previews returned an unknown code state; the sixth claimed code
presence without crop OCR support. Six of the 14 replies failed field parsing.

## Candidate v20 printed field states

An unconflicted crop OCR merchant with explicit commercial context is kept as
OCR evidence without asking Gemma to find its row again. Merchants without that
agreement still require visual adjudication. The field request distinguishes a
code printed on the current card from redemption requirements on a later page.
A readable card with no printed token may be NOT_VISIBLE; unreadable evidence
remains UNKNOWN. NO_CODE_NEEDED still requires separate crop evidence.

The field parser accepts an exact echo only when it confirms the already
established OCR code or a unique labeled expiry expression in that crop. Such
an echo establishes visibility only. Date resolution still requires OCR and
the existing timestamp and calendar checks. Candidate ownership, clipping,
model deadlines, the disabled detector, and save authority are unchanged.

On the Moto G82, the v20 APK matched its installed package hash. All eight
fixtures matched the v19 source hashes. Ownership remained 14/14, no owned
rectangle intersected any of ten labeled clips, and neither non-coupon control
produced an owned crop. Eight layout and 14 field outcomes contained no
timeouts. Saved coupon rows matched before and after.

Malformed field replies fell from six to one. IKEA kept the OCR store, offer,
and expiry; disagreement between its OCR code readings still required review.
Paytm improved from zero to two correct NOT_VISIBLE results out of six: three
were UNKNOWN and one reply failed alias validation. The previous unsupported
PRESENT result did not recur. Amazon Pay's expiry format errors did not recur,
but offer selections remained incomplete or invalid. The overlay's exact
OCR code was recognized; expiry remained unresolved. All 14 crops still
required field review. In particular, a rejected row selection still prevents
the verifier from retaining otherwise parseable visual states in that reply.

Java 17 unit tests and the debug build passed (1,384 tests, six skipped).
The candidate pipeline invariant check and `git diff --check` passed.
Device evidence: `/private/tmp/ct-gemma-v20-focused.7yuqwN` (temporary).

## Candidate v21 field validation and focused code OCR

The current Gemma crop response keeps the strict JSON envelope and layout
checks. It validates field values and crop row references independently.
Malformed or unknown offer references stay in review and no longer discard
a valid code observation. A row shared across roles is rejected for the
affected roles. A bad layout still prevents field acceptance, and partial
field acceptance leaves the candidate in review with automatic saving closed.

IKEA's page OCR produced a strict prefix of the other engine's labeled token.
The shorter reading had no standalone word box, so the old truncation check
skipped focused OCR. A prefix can now trigger a focused read when the primary
word box is available and the alternate engine groups the shorter token with
other text. The focused engine must independently return the exact full token.
The prefix itself never establishes the redeem code.

The Moto run installed the hash-verified v21 APK and replayed the same eight
image hashes as v20. It retained 14/14 expected crops, with zero overlap with
the ten labeled clips and zero crops from either non-coupon screen. All
eight Gemma layout and 13 Gemma field requests completed without a timeout.
IKEA did not require a Gemma field request. Its accepted 16-character OCR
code matched the labeled reference exactly and was bound to crop spans.

One Paytm card retained accepted NOT_VISIBLE code evidence when its offer
row failed validation. The other five code observations were UNKNOWN,
including one on a second card with an invalid offer row. The saved coupon
checksum matched before and after, and the detector was disabled.

The Java 17 build and unit suite passed (1,385 tests, six skipped). The
candidate pipeline invariant check and `git diff --check` passed. Device
evidence is in `/private/tmp/ct-gemma-v21-focused.hmu7We` (temporary).

## Candidate v22 code area observations

Five Paytm code states were already unresolved when the v21 field reply
was interpreted. An invalid offer row no longer caused those states.
The owned crops show readable promotional tiles and no printed redemption
token. A nullable answer to whether a code is printed left the model to
distinguish absence in a readable preview from uncertainty about redemption.

For crops without an exact OCR code, the request now asks for an explicit
observation of the code area before the other fields. A readable promotion
without a redemption section can establish NOT_VISIBLE only when the
candidate also has a grounded crop OCR offer and the visual layout is
trusted. Readable redemption details without a visible token can establish
absence directly. An unclear observation remains in review. Exact tokens
still require crop OCR, and NO_CODE_NEEDED still requires separate evidence.
The request count and deadlines do not increase.

The Java 17 debug build and unit suite passed (1,386 tests, six skipped).
The focused test covers positive preview evidence, a bad offer row, a partial
crop, and unclear or unsupported code claims. The detector stub was verified
in the APK. On the Moto, the installed APK hash and all eight source hashes
matched. The run retained 14/14 crops, with zero overlaps against ten labeled
clips and zero crops from the two non-coupon controls. All eight Gemma layout
requests and 13 Gemma field requests finished without a timeout. IKEA's exact
16-character OCR code matched the labeled reference and was bound to crop
spans. Saved coupon rows matched before and after.

All six Paytm code states stayed UNKNOWN. Each reply supplied a codeArea
value rejected by the enum parser. The diagnostic records the rejection,
without retaining the returned value. This regressed from one accepted
NOT_VISIBLE result in v21. The device evidence is in
`/private/tmp/ct-gemma-v22-focused.C9JdbO` (temporary).

## Candidate v24 Paytm code area transport

A Paytm-only v22 diagnostic captured all six raw codeArea values. Five
copied the OCR alias header, including the list of request-local IDs.
One returned only ALIASES. The first diagnostic attempt timed out before
field inference. The second retained all six crops and captured six values.
The diagnostic capture code and device cache file were removed.

The app validates OCR row IDs against the internal allowlist as before.
For codeArea requests it omits the redundant alias header from the text
Gemma sees. The parser continues to require a valid visual label. A v23
trial put OCR before the instructions and generated invalid JSON, so v24
retains instruction-first framing. A typed Gemma generation failure now
keeps its specific diagnostic and routes the candidate to review without
retrying the same request. The build and unit tests passed.

The six diagnostic values were the compact eight-ID header (three),
the same eight-ID header with spaces (one), the compact seven-ID header
(one), and the literal string ALIASES (one). The diagnostic data contains
only these values. In the fresh v24 Paytm run five replies failed JSON
syntax checks and one code state stayed UNKNOWN, with no accepted absence.
Candidate v25 restores the v22 response template and changes only the OCR
transport for this field, preserving the typed generation diagnostics.

The full v24 replay retained 14/14 crops with zero admitted clips,
non-coupon crops, or timeouts. Its Paytm field result failed as noted above.
The fresh v25 replay matched all eight fixture hashes, but Paytm timed out
during layout. The other seven cases kept 8/8 expected crops. CouponTracker's
Retry action recovered all six Paytm crops in revision 1 with zero clip
overlap or timeouts in that revision. All six retry field responses were
valid JSON with an invalid codeArea value and remained UNKNOWN. The v25
diagnostic recorded the rejection reason without capturing the new values.
IKEA's accepted 16-character code matched the reference in both builds.
The detector stayed disabled and saved coupon rows matched after the retry.

Device evidence is in `/private/tmp/ct-gemma-v24-focused.J5dwwx` and
`/private/tmp/ct-gemma-v25-focused.gc1Cle`. The v22 codeArea capture is
`/private/tmp/ct-codearea-diagnostic.8tlPVf/codearea.jsonl`. All are temporary.

## Candidate v26 image-only code area

The v25 diagnostic showed that removing the alias header still let Gemma
copy entire OCR rows into codeArea. v26 asks for codeArea in a separate
request that receives only the owned crop image. The OCR-assisted request
still handles store, offer, expiry, and visibility for an exact OCR code
with a bound row. Unresolved code OCR and untrusted crop layouts still go
to review. The image-only reply must be one JSON object with one allowed
codeArea label and cannot establish an exact redeem code.

The extra request uses the existing per-request timeout. The candidate
worker renews its lease on admission for both requests. The session
deadline accounts for the extra work, including the alternate OCR path.

The v25 replay captured four rejected strings containing OCR rows, product
text, or coordinates. Two more replies hit the output limit before yielding a
complete value. The device capture was removed after collection.

The Moto replay on the hash-verified v26 APK matched all eight source
images and retained 14/14 crops with zero overlaps against ten labeled
clips, zero crops from the two non-coupon controls, and zero timeouts.
All six Paytm crops recorded an accepted OFFER_ONLY observation and
NOT_VISIBLE code state. Two offers and four expiries still needed review.
Paytm layout took 147.8 seconds against the existing 150-second limit.
IKEA's accepted 16-character code matched the labeled reference exactly.
The detector remained disabled and saved coupon rows matched before and
after. The v26 build, unit tests, and pipeline invariants passed.

Temporary evidence: `/private/tmp/ct-v25-codearea.Zo2so5/codearea.jsonl` and
`/private/tmp/ct-gemma-v26-focused.65sszD`.

## Candidate v27 Paytm offer and expiry evidence

Both disputed Paytm offers already had an accepted, crop-owned OCR value.
Gemma's malformed or invalid row selection blocked the visual field.
When the separate image-only observation identifies an offer-only card,
the verifier can use the accepted OCR offer despite a broken row reference.
An unresolved expiry on such a card gets a separate image-only visibility
request when OCR has no expiry evidence. The request can establish that no
expiry is visible or flag a printed expiry for OCR. It cannot supply a date.

The v27 build and unit suite passed. On the Moto, all six Paytm crops kept
accepted offer text and visibility, with accepted NOT_VISIBLE code and
expiry states. The two prior offer failures and four unresolved expiries
cleared. The six Paytm cards still required review for separate store or
code trust checks. IKEA's accepted 16-character code matched the reference.

The replay resumed after a USB disconnect and retained 13/14 crops on the
first attempt. The clamp layout recorded the only timeout. A retry through
CouponTracker recovered the clamp crop without a further timeout, bringing
the combined count to 14/14. No owned crop intersected a labeled clip and
neither non-coupon control produced a crop. The detector stayed disabled.
Saved coupon rows matched before the replay and after the retry.
Temporary evidence is in `/private/tmp/ct-gemma-v27-focused.rbqVHK`.

## Candidate v28 grid merchant captions and review code evidence

The v27 Paytm card crops stopped at the measured tile art. The screen OCR
showed paired merchant captions in the gaps below the tiles. Without those
captions, crop extraction treated product or campaign text as merchant
evidence. The measured grid now associates aligned, single-line captions
with their own columns. The crop extends through the caption only when it
clears the existing peer exclusions. Measured boundaries and completeness
keep their original proof. The store value comes from OCR of the resulting
crop, with the caption span IDs attached to its evidence.

Verified NOT_VISIBLE code evidence can satisfy bundle validation in the
review-only path. The candidate still awaits user confirmation. Unverified
absence, UNKNOWN, and all existing crop and field conflicts still fail
validation. Automatic save still requires the existing trusted code states.

A shorter single-proposal prompt in v28 returned malformed JSON on the
IKEA control and lost its owned crop. v29 restores the previously verified
measured-ID prompt and keeps the caption and review-bundle changes.
The same clamp layout had succeeded on retry in v27. No evidence yet
identifies the cause of that intermittent timeout.

In v29, the offer parser excludes the proven merchant caption rows from
offer text. All six Paytm merchant values matched their captions and had
current crop OCR span IDs. All six code and expiry absences were accepted.
Five cards validated for review. Gemma's incomplete offer-row selection
kept the sixth in review even though crop OCR had its full offer.
v30 uses that complete OCR offer when the independent image-only
observation confirms a readable promotion and the model's offer rows are
invalid, empty, or incomplete. Complete role selections still go through
the existing field checks. Unit tests cover both rejection and recovery.

The v29 clamp layout completed on the first attempt in 42.9 seconds with
the restored prompt. IKEA's exact OCR code matched its reference.

The v30 APK on the Moto matched the installed hash before and after the
eight-case replay. The interrupted IKEA attempt was blocked by the runtime
recovery gate. The app's Retry action after recovery restored its crop and
matched the 16-character reference code using current crop OCR spans.
The completed revisions matched 14/14 crops with zero overlap against
10 labeled clips, zero crops from the two non-coupon controls, and zero
Gemma timeouts. Clamp layout completed in 41.1 seconds on the first attempt.
Its missing-field review remained. All six Paytm cards validated for review
with the correct caption stores, accepted offers, and NOT_VISIBLE code and
expiry. Saved coupon rows matched before and after. The detector stayed off.
Device evidence is in `/private/tmp/ct-gemma-v30-focused.0DuSHH`.

## Candidate v31 awarded-price offers

The clamp OCR contained an awarded-price offer using "you've won".
The offer-start rule recognized only "you won", and the offer-quality
rule did not recognize awarded-price intent. Merchant rating text also
entered the offer block. The shared rules now handle contracted and
expanded reward wording and stop at a merchant rating row. Tests cover
both apostrophes, expanded wording, and ordinary price text rejection.

The eight-case Moto replay retained 14/14 crops, zero overlap with ten
labeled clips, and zero non-coupon crops. All six Paytm cards validated
for review. IKEA matched its exact 16-character code. The clamp's offer,
store, code absence, and visual verification were accepted. Its remaining
review reason is EXPIRY_STATE_UNTRUSTED because relative hours are unsupported.
Clamp layout completed in 42.1 seconds. No request timed out in this replay.

Native progress diagnostics now record elapsed time, output character count,
future completion, and settlement without response content. A slow Paytm
field request emitted no output at 75 seconds and completed generation at
113.5 seconds, then settled promptly. This establishes variable native
generation latency in this run. The earlier clamp timeout has insufficient
phase evidence to identify its historical cause. It remains unproven.
The build and unit tests passed. Detector remained disabled and saved coupon
rows matched. Temporary evidence is in `/private/tmp/ct-gemma-v31-focused.uCq9By`.

## Candidate v32 field rules and phone replay

The remaining review cases were traced to the v31 owned crops. The two
Portronics screenshots printed hour countdowns with reliable EXIF capture
times. Both Portronics and Airtel printed the merchant in distinct logo and
heading boxes. The Amazon Pay pharmacy crop showed a currency glyph that
OCR misread and a date line that entered the offer proposal. The Bazaar
headline ended in a visible ellipsis before the cashback cap.

The field changes resolve OCR hour countdowns only from reliable capture
metadata, resolve explicitly labeled yearless dates against the capture
year, and use distinct logo and heading OCR boxes as corroboration near
the offer. Domain-and-merchant labels and suspect cashback amounts can
receive a bounded OCR reread. The app still requires crop evidence for
exact values. Expiry text stays outside the offer, and a hidden cashback
cap remains unresolved. The unit suite, debug build, diff check, and
updated timestamp authority invariant passed.

The same eight screenshots ran on the hash-verified v32 APK. IKEA matched
the exact code and was the only owned crop. Five layout requests reached
the 150-second deadline before field extraction, including Paytm, both
Portronics screenshots, Amazon Pay, and overlay A. Both non-coupon controls
produced zero crops and saved coupon rows matched. Detector remained off.
The five field issues and Paytm preservation remain unverified on v32.

Native telemetry showed slow or absent token production before the
deadline. Paytm had no output at 105 seconds and 20 characters at 135
seconds. Clamp had 69 characters at 135 seconds with generation still
active. The phone also reported reduced CPU frequency limits during the
run. That observation does not establish the underlying cause.

Evidence is in `/private/tmp/ct-gemma-v32-focused.Fd1Way`.

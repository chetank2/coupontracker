# Printed expiry formats · Revision 1

PR #189 P2, high risk. Start at 484514ad7d47abe2859913b86b9e230b12da416f. A person reviewing a labelled expiry should see the verified day and its attached clock whether the day uses slashes, hyphens, abbreviated or full English months. The policy must agree with the extractor's local day and reject invalid or ambiguous instants. Keep OCR detection, relative evidence, ownership, persistence, automatic saving and release artifacts unchanged.

Reproduce both failures with the real extractor. Cover clock, format, date, DST, action boundary and timestamp controls. Run Java 17 debug and release tests, debug assembly, invariant and diff checks. Require independent verification and specific publication approval. Revert the scoped implementation to restore the previous rejection behavior.

## Ownership and safety

CandidateExpiryResolutionPolicy owns printed-day comparison. ExpiryDateExtractor still supplies the parsed day. Support only a four-digit year with a day-first slash, hyphen or English month. Match the supplied local day before applying the single attached 12-hour clock. Reject invalid dates, multiple expiry signals, unrelated clocks as refinements and DST gaps or overlaps. Preserve date-only handling and the reliable timestamp requirement for relative or yearless values. CandidateCropExtractionService can offer only a span-backed review hint across an action boundary. No change to save eligibility.

The pre-fix policy run returned null on both “Expiry: 31/12/2026, 11:59 PM” and “Expiry: 31 December 2026, 11:59 PM” after the extractor produced the expected day. See the 2026-12-18 entry in dynamic memory for the failure analysis and limits.

## Revision 2 · Strict day-first hyphen tokens

The additional real extractor test exposed an earlier loss. The lenient ISO pattern interpreted 31-12-2026 as 0037-06-15. Extend scope only to ExpiryDateExtractor and its tests. Before trying common patterns on direct, labelled or captured values, parse exact cleaned day-first hyphen tokens strictly. Invalid days return no date. This is the sole exception to unchanged date-only behavior. Preserve ISO and other formats and keep the candidate's independent day agreement check.

## Local verification

After the two original failures and the separate upstream hyphen failure, Java 17 aggregate validation passed with 1,735 passes and 7 skips per variant. Debug assembly and both AI and candidate invariants passed. The focused controls exercise extracted days and span-backed review hints. No device test or update to the signed binary was part of this change.

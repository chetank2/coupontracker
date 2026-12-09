# Offer/code disjointness and expiry grounding

## Failure

Candidate extraction previously selected parser and role-resolver offer text
before separately owned exact code evidence was settled. An offer proposal that
included the redeem code could therefore win arbitration and blur two field
roles. The later disjointness check could reject the bundle, but it could not
select a simultaneously available clean offer proposal.

Missing expiry was also not itself a field-visual-state trigger. A crop with an
otherwise trusted code and boundary could skip Gemma without grounding whether
expiry was truly absent or merely missed by OCR.

## Correction

- Exact crop-owned code evidence is resolved before offer arbitration.
- `CandidateOfferProposalPolicy` rejects only offer proposals containing that
  separately owned exact code. A sole compatible clean proposal may win.
- Conflicting clean offers require span-role adjudication. If every supported
  proposal consumes the code, the result remains
  `OFFER_CODE_ROLE_INSEPARABLE`.
- A Gemma offer role is accepted only when its span IDs do not overlap the code
  role and its OCR text does not contain the separately owned code.
- An unresolved expiry now requires crop visual-state verification. Gemma may
  ground only `PRESENT`, `NOT_VISIBLE`, or unresolved state; it never supplies a
  date. Accepted `NOT_VISIBLE` permits a null date. `UNKNOWN`, malformed OCR
  expiry signals, relative hours, and conflicting signals remain review.

The expiry value contract is unchanged: use an absolute crop-OCR date, or
calculate relative days only from a reliable screenshot timestamp. No other
expiry calculation was introduced.

## Evidence and remaining risk

Focused tests cover clean-offer selection beside a contaminated proposal,
conflicting clean offers, all-contaminated offers, explicit expiry
`NOT_VISIBLE`, unresolved visual expiry, and malformed/unsupported relative
expiry remaining review. Full Gradle and device corpus verification remain the
orchestrator/Tester's responsibility; this slice does not change automatic-save
policy.

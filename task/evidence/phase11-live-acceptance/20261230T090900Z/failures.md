# Failure register · one strict task failure

## EN09 · English · FALSE_ABSTENTION · High severity, P1

“Explain the PL326 exchange requirements and exceptions together.”

Expected both ear pads required and snapped frame excluded, citing palm.pdf#2. Actual “I could not verify this policy.” No citations. [Turn](turns/EN09.json) shows palm.pdf#2 first at scoped RRF, reranking and final retrieval. The selector completed normally with two output tokens. Raw selector text is UNKNOWN. No validated evidence was emitted.

**Evidence completeness.** The [offline predicate probe](facet-probe.txt) used the compiled PolicyEvidence.requestedFacets on the exact question and page. FULL_RULE matched “and exceptions”. REQUIREMENT, EXCLUSION and CONDITION recognized “bring both ear pads” and “A snapped frame rules out an exchange.” RULE failed, so requestedFacets returned false. PolicyEvidence.completeLookup and complete can therefore reject sufficient evidence even with the right page. This defect is reproduced independently. Whether PolicyAnswers.choose also returned NONE cannot be determined.

**Proposed M3.23.** Validate explicitly requested requirements and exclusions independently of a duration or coverage rule. Retain product, policy and source checks. Add offline tests for imperative requirements plus disqualifiers on one and adjacent pages, absent facets, unrelated products and a genuine rule-plus-condition request. Assert exact citations and safe abstention on missing evidence. Record sanitized selector outcome and validation reason separately.

**Proposed M3.24, P2.** Extend grounded Khmer explanations to conditions and exclusions. Prioritize KM15 and KM08, then the six English-only substantive replies. Verify with bilingual reviewers and independent fresh cases. No code fixes or paid reruns in this diagnostic.

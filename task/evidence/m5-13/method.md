# M5.13 offline routing and prefix diagnostic

30 December 2026 · Live acceptance blocked. DeepSeek host resolution failed before any authenticated call. The [offline output](offline.txt) came from `python3 scripts/m513/replay.py` in the Phase 11 worktree using the locally compiled backend and the classpath from the PromptPrefixTest Surefire report. No customer records, credentials or provider requests were used.

## Matched routing and output budgets

The [archived DeepSeek A rows](../m5-deepseek/results.csv) contain 15 English and 15 Khmer direct prompts. The replay exercises the production standalone reply classifier and cost ledger caps. A uses the 1,024 ceiling. B and C enable local replies and adaptive caps. This isolates the general chat branch immediately before inference. It does not predict which turns the app would route through tools, refusal, RAG or its smaller evidence selector. B and C share routing, and the additional C components are probed separately below.

- Eight standalone social turns bypass inference in each optimized arm. Their archived peak estimate totaled USD 0.00214764, or 7.28% of the historical USD 0.02951124. Holding all other answers fixed would leave USD 0.02736360. This sensitivity calculation excludes prompt changes, altered generations and real billing conditions.
- Aggregate output ceilings move from 30,720 to 19,400. A ceiling measures a maximum allowance. Actual token consumption and savings remain unknown.
- The archived Khmer comparison at ID 12 used 601 output tokens against a 500 ceiling. English and Khmer definitions at IDs 23 and 24 used 346 and 494 against 200. A new generation might fit or fail. Review these cases for completeness in the next live diagnostic before enabling the feature.

## Separate cache probes

The 12-turn shopping fixture uses six retained turn pairs and changing optional state. The historical conditional workflow is reconstructed with SessionState.laptop. Current MemoryManager and ContextBuilder preserve at least one identical leading message on 11 of 11 transitions, versus 8 of 11 historically. The last five transitions share only the system message after history rolls over. Message identity measures a reuse opportunity. All current arms already contain the stable workflow, which has no independent runtime switch.

For a separate retrieval check, five of the archived prompts match the current policy-question recognizer. Production PolicyCache processed synthetic vectors with an in-memory store, one actor, and a fixed model. Cold lookup recorded five misses. Exact replay recorded five hits. The workload has no warm hits on its first pass. Redis, reference revalidation, real embeddings and actual provider cache metadata remain unmeasured.

Live M5.13 still requires matched end-to-end runs with the application budget enforced, reviewed answers, first meaningful SSE text and completion times, actual usage and cache metadata. Do not promote the treatment on these probes alone.

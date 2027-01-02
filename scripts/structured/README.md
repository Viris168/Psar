# Structured shop policy experiment

This isolated development overlay runs the 102 AI practice prompts in three rotated orders. The public app and the prior JSON writer remain unchanged. The shared test harness builds and checks the original overlay first. Only the scratch classpath receives this replacement PolicyWriter and rules table. The customer authorization checks, public passage verification, privacy checks, isolated test data, provider model, output budget, retry limit, cost ledger and spending guards are inherited from that harness. No checker is called.

## Decision path

1. Check every eligible page against its exact title, page and English text in rules.tsv. Abort on a mismatch. Each tab-separated row has product, topic, page key, numeric quantity (0 for qualitative rules), English source text, and Khmer rendering.
2. Ask the current provider to return JSON intent items and customer quantities. This call gets the 17 public passages and screened query. It never gets the key. One retry is permitted for invalid extraction.
3. Look up the product and topic in the rule table. Check the facet against the allowed combinations. Unresolved facets receive a localized gap statement. Where applicable, the app also gives the related policy. The app computes supported comparisons, balances and dates. No generated prose reaches the customer.
4. Resolve citations from the live authorized passages. Recheck access around calls and before display.

An allowed facet can still be a misclassification. Numeric presence checks cannot prove that a quantity was assigned to the correct role. An omitted subquestion cannot be identified by the renderer. A generic gap may not say enough about the missing part. Only the recorded development examples were evaluated.

## Running

From the psar repository root, use the same local test configuration and prerequisites as scripts/policy_writer. Run `python3 -B scripts/structured/benchmark.py`. This uses paid model calls for missing turns. Completed results in the sibling bilingual/ai-practice/structured folder are reused. A pending turn blocks replay. Keep each version in its own directory. Do not mix output from different versions. RuleChecks runs before the first provider call.

## Offline scope checks

With a disposable policy-writer overlay build containing the instrumented HybridRetriever, classes/rules.tsv and cp, run the following from the repository root. This recompiles the structured writer and its tests into the scratch build. It reads archived extractions and never starts the benchmark or calls a model.

```sh
python3 -B scripts/structured/replay_gaps.py "$BUILD_DIRECTORY" ../bilingual/ai-practice/structured/failures.csv
```

The topic checks apply only to the exact 17 verified passages. Replay expectations live in test code. The customer-facing decoder receives no practice IDs or answer key.

For the other four historical failure categories, use the same offline build and archive with the additional flag.

```sh
python3 -B scripts/structured/replay_gaps.py "$BUILD_DIRECTORY" ../bilingual/ai-practice/structured/failures.csv --other
```

This checks 38 recorded extractions using reviewed document pages, required phrases and selected forbidden phrases. The default command still checks the original 37 unresolved decisions. Each command runs the local rule checks as well. Neither measures performance on unseen questions.

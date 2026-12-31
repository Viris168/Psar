# M5.13 supplemental conversation · offline preparation

[History generator](../../../scripts/m513/history_probe.py) prints a frozen 12-turn schedule. The matched comparison has its own denominator of 30 tasks per arm. Exclude this single C conversation from every matched cost and quality calculation. The [previous comparison](../../evidence/phase11-live-acceptance/20261230T051937Z/cost-method.md) left six-pair eviction and definition caps unverified and interrupted the Khmer comparison. Its run is closed.

From the Phase 11 worktree, inspect the schedule and run only the focused checks with Python 3 and a JDK.

```sh
python3 -B scripts/m513/history_probe.py
python3 -B -m unittest discover -s scripts/m513 -p test_history_probe.py -v
```

The tests verify the schedule digest, question isolation, warm repeats and actual Java social and output-budget classifiers against the matched and history inputs. They cannot verify the final route, prompt retention, cache hits or savings. The [chat fixture](history.csv) and previously evaluated M3.26 policies are diagnostic inputs.

## Review for a separately authorized future run

Use one new synthetic customer, fresh cache namespace and one conversation for MT01–12. Keep the application budget, safety controls and ledger enabled. Never submit expected answers or evidence labels. Record attempts once, without retrying incomplete streams.

- MT01–02 should reach general chat at 200 tokens each. MT03 should finish a complete Khmer comparison at 500 tokens. MT04–08 should use the complex allowance of 1,000. Compare each answer to the expected concept in the requested language. Count truncation, an unsupported abstention or a route mismatch separately.
- Confirm the six-pair history setting. Inspect retained turn IDs before generation. MT07 should see MT01–06 and MT08 should see MT02–07. If any prerequisite pair is ineligible or the context limit binds early, mark the eviction probe inconclusive. Message count alone cannot prove which pair was removed.
- MT09–10 should miss the evidence reference cache. MT11–12 repeat them exactly and should hit. Validate the required public citations and content on both passes. Keep the actor, language per repeated question, model and index revision unchanged. Record actual provider hits and misses separately from Redis.
- Report first meaningful SSE and completion latency separately, with nearest-rank P95, stream errors, actual token usage, cost and held reservations. Require 12 complete reviews and first-text P95 at most 3,000 ms. Unknown usage or unsettled costs block cost conclusions. This conversation alone cannot justify rollout.

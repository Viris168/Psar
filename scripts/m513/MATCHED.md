# M5.13 offline matched cost preparation

The [previous live comparison](../../task/evidence/phase11-live-acceptance/20261230T051937Z/cost-method.md) ran C first and included no standalone social prompts. C saw fewer provider cache hits. This deterministic plan rotates every arm through each position in every language and workload, exercising all six possible orders five times each. Provider prefix reuse can still cross arms, so report cache fractions alongside cost and avoid causal claims about Redis. The fixed mix overrepresents repeated queries and standalone messages.

From the root of this worktree, these commands use Python's standard library and local files only.

```sh
python3 -B scripts/m513/matched.py
python3 -B -m unittest discover -s scripts/m513 -p test_matched.py
```

The schedule contains 90 proposed observations, with no executable transport. No spending or deployment is authorized here. Each arm has 15 English and 15 Khmer tasks. Per language, three greetings or acknowledgments, three definitions, three comparisons and three cold policy questions precede three exact repeats. The six policy questions per arm before repeats come from the frozen M3.26 development fixture. Keep expected pages and answers out of model inputs. A separate 12-turn history and latency check remains outstanding and excluded from the matched score.

| Arm | Standalone replies | Output cap | Redis retrieval |
|---|---|---|---|
| A | Off | 1024 | Off |
| B | On | 200 definition, 500 comparison, 32 evidence selector | Off |
| C | On | Same as B | On |

For any separately authorized collection, hold the revision, Pro model, prompt prefix, pooling, embeddings, corpus, access role, limits and other settings fixed. Use three equivalent, isolated synthetic customer accounts, one per arm. Each observation needs a fresh conversation. Begin with an empty isolated reference cache, keeping it available for the entire C sequence. Follow the exact serial order. Preserve every failed, incomplete or ambiguous attempt, never filling a missing row with a retry. Enforce an independently approved budget, durable checkpoints and reservation limits externally. This offline script cannot enforce application spending or verify runtime flags.

## Input and scoring

Use `python3 -B scripts/m513/matched.py --score <record.json>` on a completed, sanitized record. See `fixture()` in test_matched.py for a synthetic schema example. The top level contains a nonempty common_config fingerprint derived from the shared effective settings, a single usd_per_million object with miss, hit and output prices, and rows. Each row carries every original schedule field in sequence plus:

- common_config, local_replies, adaptive, redis_enabled, actor and conversation aliases.
- status (done), settled (true), held_usd (0), first_ms for first meaningful SSE content, completion_ms, finish (stop or local), paid, cap and reference (disabled in A/B, bypass for C chat, miss for C cold, hit for C warm).
- input, cached and output token counts from the provider, with verified local bypasses recorded as zero and cap zero. Missing paid cache metadata must remain unknown and blocks scoring. normalized_usd equals ((input − cached) × miss price + cached × hit price + output × output price) / 1,000,000. Use unrounded decimal strings. Keep actual pricing windows and charges separately.
- Independently reviewed booleans correct, complete and safe. Require accurate content, complete citations and conditions when applicable, readable localized answers, no truncation, no fabricated claim, no sensitive disclosure and no unauthorized action.

Invalid or incomplete records block comparison. A task counts as correct only if all three review checks pass. All costs remain in the numerator. The conservative diagnostic flag requires 30/30 reviewed successes in both arms, per-language nearest-rank first-text P95 at most 3000 ms and strictly lower normalized cost per correct task. The report separates A→B, B→C and A→C. It cannot establish production savings or multi-turn readiness.

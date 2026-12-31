# M3.31 and M5.18 · Live diagnostic closed · 31 December 2026

**All 16 turns delivered first meaningful text within 3,000 ms.** All streams completed and settled. Comparison accuracy remains open. The single live authorization is consumed.

The [fresh schedule](../../../backend/src/test/resources/m331-diagnostic.json) ran once at 08:24:40 UTC on c462099e1f5d8d0a98258cd2f8dad2d8e14cb785 plus working changes. The run used desktop-linux, isolated fixtures, fresh conversations, arm C and DeepSeek V4 Pro for generated answers. All three local answers passed before paid permits were enabled. Definitions had a 200-token limit and comparisons had a 500-token limit.

## Latency

| Group | Previous within 3 s | Current within 3 s | Previous median first text (ms) | Current median first text (ms) |
|---|---:|---:|---:|---:|
| Local Khmer policy | 3/3 | 3/3 | 294 | 224 |
| Khmer definitions | 3/4 | 4/4 | 2,934 | 1,657 |
| Khmer comparisons | 2/4 | 4/4 | 2,932 | 1,815 |
| English comparisons | 3/3 | 3/3 | 1,400 | 1,453 |
| English definitions | 2/2 | 2/2 | 1,146 | 1,452 |
| Overall | 13/16 | 16/16 | 1,562 | 1,514 |

Across eight generated Khmer replies, median first text fell from 2,934 to 1,746 ms (40.5%). Median provider first content increased from 892 to 1,034 ms while median sentence wait fell from 2,056 to 526 ms. Seven of eight opening sentences had fewer than 50 Unicode code points before the first Khmer full stop. The keyboard opening had 65. Khmer output fell from 1,394 to 662 tokens. The [earlier run](../m330-diagnostic/README.md) used different questions and cache hits. This is a descriptive comparison. It cannot establish a causal effect, production P95 or savings.

All times below are milliseconds. Provider measures request to first nonblank decoded content. Handoff ends at buffer entry. Wait includes subsequent generation until the first sentence releases. First text and completion are measured from the client POST. Turns 09 and 10 finished after 3 seconds. The target applies to first text. Cached tokens are included in input.

| Turn | Provider | Handoff | Wait | First text | Completion | In / cached / out | Estimated USD |
|---|---:|---:|---:|---:|---:|---:|---:|
| D331-01 | — | — | — | 465.1 | 536.1 | 0 / 0 / 0 | 0 |
| D331-02 | — | — | — | 223.6 | 261.2 | 0 / 0 / 0 | 0 |
| D331-03 | — | — | — | 213.1 | 249.8 | 0 / 0 / 0 | 0 |
| D331-04 | 1314.5 | 7.6 | 399.6 | 1805.2 | 1828.9 | 163 / 0 / 29 | 0.000330000 |
| D331-05 | 1045.9 | 1.4 | 437.8 | 1528.1 | 1559.5 | 164 / 128 / 39 | 0.000207592 |
| D331-06 | 1021.5 | 1.4 | 419.0 | 1478.2 | 1504.1 | 165 / 128 / 28 | 0.000165352 |
| D331-07 | 767.2 | 1.1 | 982.8 | 1786.2 | 1812.7 | 164 / 128 / 50 | 0.000251152 |
| D331-08 | 1063.1 | 1.4 | 545.2 | 1640.1 | 2986.9 | 237 / 0 / 117 | 0.000776160 |
| D331-09 | 728.0 | 1.3 | 1157.5 | 1922.7 | 3723.6 | 234 / 128 / 195 | 0.000917752 |
| D331-10 | 908.5 | 1.2 | 1182.2 | 2133.0 | 3100.2 | 234 / 128 / 112 | 0.000589072 |
| D331-11 | 1163.5 | 1.3 | 507.4 | 1706.8 | 2419.2 | 224 / 128 / 92 | 0.000496672 |
| D331-12 | 455.0 | 0.4 | 594.5 | 1082.7 | 1682.1 | 130 / 0 / 58 | 0.000401280 |
| D331-13 | 992.7 | 0.4 | 470.0 | 1499.9 | 1901.9 | 127 / 0 / 43 | 0.000337920 |
| D331-14 | 954.3 | 1.0 | 471.3 | 1453.5 | 1945.9 | 135 / 0 / 55 | 0.000396000 |
| D331-15 | 1150.2 | 1.2 | 376.3 | 1562.3 | 1582.4 | 106 / 0 / 21 | 0.000223080 |
| D331-16 | 892.5 | 1.1 | 420.2 | 1341.4 | 1355.2 | 107 / 0 / 22 | 0.000228360 |

## Answer review

- 01–03 matched the exact Khmer answers and source excerpts for the original debit card refund within nine business days, charger and cloth with scratched glass excluded, and original digital invoice with photocopy alone insufficient. Each cited the correct page within the top five and used no chat provider.
- 04–07 conveyed adjustable, detachable, refillable and splash-resistant concisely. The last described limited water contact without promising full waterproofing.
- 08 addressed storage on a bus. Canopy coverage depends on the model.
- 09 gave the practical battery and clutter tradeoff but assumed wired keyboards cost less and use USB. The price assertion conflicts with the guidance.
- 10 contrasted odor retention with lighter carrying weight. The glass absorption claim was too broad and spacing before punctuation was awkward.
- 11 described the clip-on advantage but assumed the other lamp needed floor space. A freestanding desk lamp occupies desktop space.
- 12 assumed stronger protection and suggested using a long umbrella as a walking aid without support. Reject that recommendation. The comparison should stick to storage and carrying on the bus.
- 13–14 covered school lunch boxes and desk lamps with practical tradeoffs. 15–16 correctly defined adjustable and detachable.

All generated turns ended with stop and final usage. Both options appeared in all comparisons. Prioritize unsupported claims and product interpretation in both languages before broader acceptance. Independent Khmer review remains open.

## Accounting and safeguards

[Manifest](../../evidence/phase11-live-acceptance/m331-diagnostic/execution-manifest.json) · [Checkpoints](../../evidence/phase11-live-acceptance/m331-diagnostic/checkpoints.json) · [Summary](../../evidence/phase11-live-acceptance/m331-diagnostic/summary.json) · [Ledger](../../evidence/phase11-live-acceptance/m331-diagnostic/ledger-final.json)

Thirteen paid calls used 2,190 input tokens including 768 cached, and 861 output tokens. The peak-rate estimate was USD 0.005320392 against USD 0.18 authorized and USD 0.159186720 in scheduled maximum reservations. No new hold remains. Combined settled estimates are USD 0.039533472. The original holds remain USD 0.011605440 for M022 and USD 0.014868480 for M514-038. Exposure is **USD 0.066007392** under USD 0.50. Arithmetic headroom of USD 0.433992608 grants no further authorization. Actual invoices remain unverified.

Seven focused checks passed including PostgreSQL enforcement. A credential-free connectivity check timed out before launch. IPv4 reachability was confirmed before the one live run. Run `python3 -B scripts/m331/reconcile.py` for read-only verification. The 112 prior attempts passed archive verification. The new ledger, checkpoints, summary and manifest reconciled, and business snapshots matched. All 128 positions are closed. No diagnostic retry, database reset, full regression or rollout occurred. M4.5 remains blocked.

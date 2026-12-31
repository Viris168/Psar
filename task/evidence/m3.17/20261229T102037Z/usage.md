# Usage

The main 450 completed turns used 154 measured logical Gemini streams, 30,040 input and 228 output tokens, 184 direct answers and 112 local abstentions. The final provider selection was NONE for 34 turns, including one supported miss. The unsupported model-identity case was an incorrect answer. The combined paid-rate estimate is USD 0.009582 for 450 turns, or USD 0.02129 / 0.21293 / 2.12933 per 1,000 / 10,000 / 100,000 at this mix. See cost-report.csv for separate projections.

Across matched historical completions the new code made 16 calls instead of 68, avoiding 52 of 68 (76.47%). Estimated cost fell from USD 0.0028168 to 0.0010077 (64.23%). No equivalent full historical 300- or 450-question measured baseline exists. Avoid projecting this matched comparison onto the new corpus. The optimization configurations measured retrieval only.

Separate usage outside the main 450 includes 375 input and 2 output tokens for two streams in the 15 additional cases. Earlier interrupted attempts recorded 12 calls using 2117 input and 25 output tokens after excluding the 29 restored rows. The HTTP 503 had no reported token count. Browser and HTTP probe usage, separate context cache and thinking tokens and actual charges were unavailable. No missing values were imputed.

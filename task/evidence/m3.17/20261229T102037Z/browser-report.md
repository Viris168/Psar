# Authenticated browser verification

Chromium 159.0.8154.6 drove React/Vite on localhost:5173 through Spring on port 8080, a separate migrated PostgreSQL database, Redis, RabbitMQ and CPU Ollama. Three synthetic users had distinct roles and passwords. No seeded replies or HTTP mocks were used.

The initial helper tested live catalog lookup and history. The expanded helper also posts a policy condition lookup, checks the SSE response, verifies both original passages in the UI, opens each source, reloads and waits for token refresh, verifies citations again, checks horizontal overflow, logs out and verifies protected navigation. All 12 combinations passed again after the mixed-order fix. See final-browser-matrix.txt. The legacy optional pre-existing citation thread was off. Live policy mode was on.

| Role | English 375 | English 1440 | Khmer 375 | Khmer 1440 |
|---|---|---|---|---|
| Customer | PASS | PASS | PASS | PASS |
| Staff | PASS | PASS | PASS | PASS |
| Admin | PASS | PASS | PASS | PASS |

Additional controls on the isolated stack included admin publication and customer memory opt-in, remember, correct, forget and revoke. Initially missing synthetic profiles caused an admin login timeout. Creating profiles fixed /me. An early combined probe timed out during the application admission limit. On rerun the two-page Gemini selection displayed in English in 1368 ms and Khmer in 1338 ms. Both sources, refresh and logout passed. Stop and retry were clicked and a cited answer rendered in 5246 ms. These are UI elapsed times, separate from SSE. The memory flow and full matrix were repeated on the last build. The controls are separate probes, not a claim that every control was exercised in each cell. Same-tab direct account switching and a full role-change browser flow were not certified.

Use the original browser setup in the acceptance document with a seven-day two-page PDF, then run `M3_LIVE_POLICY=true node scripts/verify-phase11-m3-browser.cjs` and `node scripts/verify-phase11-m3-controls.cjs MODE` for the additional controls. Use synthetic accounts and separate rate windows.

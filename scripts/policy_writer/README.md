# All-passages JSON writer experiment

This development harness compiles an overlay into a temporary copy of the backend. The normal app, public endpoints and production selector are unchanged. The human test set is excluded. The original paired retrieval experiment is preserved at e8dd636. The all-passages measurement used 593a176. The subsequent bracketed uncertainty normalization was evaluated offline only.

## Scope

The driver pins the 102 AI practice questions by SHA-256, opens a fresh conversation for each, and only admits the exact test input for the signed-in customer. It sends the screened question and all 17 eligible public passages to the existing model. No history, private orders, account tools or answer key are provided. Access, passage identity and content are rechecked around generation and before display. The guard rejects non-public data in diagnostic records. Captured drafts and rejection reasons are restricted to this isolated synthetic corpus.

The writer requests JSON object mode. Each answer item has text and an array of passage numbers. The app resolves and renumbers citations, caps the response at five distinct sources and renders only verbatim question excerpts for partial gaps or a localized refusal for the ALL marker. The parser checks structure and script. It cannot verify the meaning of a citation or the truth of a claimed gap. There is no checker call. A rejected completed draft gets one fresh, separately metered attempt with the same model and output budget. A second rejection gives a localized refusal. Transport failures remain errors. The old plain-text parser and filter are for archived tests only.

Run `python3 -B scripts/policy_writer/repeat_json.py` from the repository root for three rotated runs under `bilingual/ai-practice/json-final`. Each worker uses fresh disposable test databases as the existing spending guard requires. Completed turns are skipped. Investigate any pending record before continuing. The measured delay includes both attempts and excludes test environment startup. The workers run concurrently so these figures describe loaded conditions.

## Workspace commands

Run from the psar repository root with Python 3.12 and Java 21 or newer. The existing Maven cache, ChatControllerTest report, pending baseline edits, sibling bilingual/lab harness, AI practice files, isolated test configuration and local Docker images are required.

- python3 -B scripts/policy_writer/diagnose.py captures new samples for the ten original fallback IDs using the earlier revision. Settled records are skipped. The original raw drafts were never stored.
- python3 -B scripts/policy_writer/raw_report.py renders the new samples.
- python3 -B scripts/policy_writer/run.py builds the scratch overlay, runs offline checks and one metered development sequence in json-single. A pending record stops the run for investigation. Preserve previous evidence. Never combine results from different versions.
- python3 -B scripts/policy_writer/paired_report.py renders the saved answers, judgments, citations, regressions and evidence archive without provider calls. The older report.py is for the first experiment only.
- sh scripts/policy_writer/check.sh BUILD_DIRECTORY runs the offline unit checks against a temporary build from run.build(). Replay.java also supports a second argument for testing a directory of 102 recorded drafts offline.

The historical paired review uses writer and checker judgments in that order. A is a correct answer, R a correct refusal, W a wrong answer, F a wrong refusal and X an error. Issues identify exceptions by numeric prompt and one-based draft line. Recheck every judgment if outputs change.

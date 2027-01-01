# All-passages writer and checker experiment

This development harness compiles an overlay into a temporary copy of the backend. The normal app, public endpoints and production selector are unchanged. The human test set is excluded. The original paired retrieval experiment is preserved at e8dd636. The all-passages measurement used 593a176. The subsequent bracketed uncertainty normalization was evaluated offline only.

## Scope

The driver pins the 102 AI practice questions by SHA-256, opens a fresh conversation for each, and only admits the exact test input for the signed-in customer. It sends the screened question and all 17 eligible public passages to the existing model. No history, private orders, account tools or answer key are provided. Access, passage identity and content are rechecked around generation and before display. The guard rejects non-public data in diagnostic records. Captured drafts and verdicts are restricted to this isolated synthetic corpus.

The first call uses the existing adaptive answer budget and generates citation-prefixed claims or explicit uncertainty. No selector is invoked. The parser normalizes limited presentation variants and validates source indices, language script and citation bounds. A blocked draft falls back to a localized refusal. The second call uses the same provider, model and output limit, a separate cost reservation and the same turn deadline. It must return one ordered verdict per draft line. The checker can remove a line but cannot introduce a new factual assertion. A failed verdict format blocks display. This is a model judgment, not a proof of factual support.

Both measured versions use one shared draft. The writer time is measured when the first response is validated. Checked time additionally includes the second call and verification. Blocked drafts have no second call and use the same terminal time in both arms. The checked cost includes the first call. Each new batch uses fresh test infrastructure with the same settings and spending guard. The results reflect one sample per prompt and are not a blind evaluation.

## Workspace commands

Run from the psar repository root with Python 3.12 and Java 21 or newer. The existing Maven cache, ChatControllerTest report, pending baseline edits, sibling bilingual/lab harness, AI practice files, isolated test configuration and local Docker images are required.

- python3 -B scripts/policy_writer/diagnose.py captures new samples for the ten original fallback IDs using the earlier revision. Settled records are skipped. The original raw drafts were never stored.
- python3 -B scripts/policy_writer/raw_report.py renders the new samples.
- python3 -B scripts/policy_writer/run.py builds the scratch overlay, runs offline checks and the metered development sequence. A pending record stops the run for investigation. Preserve previous evidence. Never combine results from different versions.
- python3 -B scripts/policy_writer/paired_report.py renders the saved answers, judgments, citations, regressions and evidence archive without provider calls. The older report.py is for the first experiment only.
- sh scripts/policy_writer/check.sh BUILD_DIRECTORY runs the offline unit checks against a temporary build from run.build(). Replay.java also supports a second argument for testing a directory of 102 recorded drafts offline.

The paired review uses writer and checker judgments in that order. A is a correct answer, R a correct refusal, W a wrong answer, F a wrong refusal and X an error. Issues identify exceptions by numeric prompt and one-based draft line. Recheck every judgment if outputs change.

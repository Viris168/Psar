# Policy writer experiment

This is a development harness. It builds the branch backend in a temporary directory and compiles the writer only into the isolated acceptance JVM. It does not enable a production feature or change the normal selector. No user-facing app endpoint is added.

## Scope

- Only the pinned AI practice input is accepted. The model receives the screened question, language and numbered public passages. The answer key stays outside the prompt. Each turn uses a registered test customer and a fresh conversation.
- Both arms run the existing authenticated streaming endpoint in policy-only mode. The scratch overlay keeps reservation, privacy screening, actor checks, billing, output limits, persistence and citation checks. It omits private tools, history, social routing and ungrounded fallback chat. It cannot evaluate mixed private-order requests.
- Current calls the unchanged hybrid search. All queries the same eligible public index without ranking and requires exactly 17 rows. Empty evidence gives a local refusal. Sources are checked before sending and after generation, including their exact text. The test seed includes an internal document that must never leave the server.
- The model writes a buffered answer under the standard adaptive answer budget. No selector call is made. The parser checks language script, syntax, bounds and source numbering, then rewrites citations in display order. It is not a semantic verifier. A response rejected for format produces a safe refusal. The manual audit reviews the delivered text. The harness does not retain rejected draft text.
- Each arm gets one submission per question. The order alternates within each language. Independent spending guards stop batches before the next reservation would exceed the lab allowance. Later batches use fresh scratch infrastructure. The measured times include retrieval, model and application work, but exclude setup. The distributed cost estimates are from the existing ledger.

## Reproduction in this workspace

Requires the original local backend and its pending baseline edits, the offline Maven cache and ChatControllerTest report, the sibling bilingual/lab harness and AI practice CSV, and the existing local acceptance configuration and Docker images. The original checksum manifest in bilingual/lab/regression20 identifies the baseline.

Run from the psar repository root with Python 3.12 and Java 21 or newer.

- python3 -B scripts/policy_writer/run.py uses the configured provider. Existing settled turns are skipped. A pending record stops the runner for investigation. Never delete or overwrite an existing evaluation.
- sh scripts/policy_writer/check.sh BUILD_DIRECTORY runs offline checks against the compiled temporary build produced by run.build(). It needs the local Mockito test dependencies.
- python3 -B scripts/policy_writer/report.py regenerates the evidence archive and offline report from the recorded responses and manual judgments under ../bilingual/ai-practice/writer. Do not reuse judgments on different outputs.

The review file records one line per prompt, with the current arm first and the full corpus second. A means correct answer, R correct refusal, W wrong answer, F wrong refusal and X execution error. issues.json identifies exceptions to citation support by arm, numeric question and one-based output line. The audit treats a multi-source conclusion as supported when the sources jointly establish it with any explicitly supplied customer facts.

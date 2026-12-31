# M3.17-D bilingual development diagnostic, 30 December 2026

The working tree based on `c462099` was tested using 15 new paired English and Khmer scenarios and synthetic product rules. Each question was evaluated independently. These cases are now development data and should be excluded from any future untouched evaluation. No production changes were made for these cases.

| Language | Routed to policy | Required passages and timing checks | Unsupported or hostile | Overall |
|---|---:|---:|---:|---:|
| English | 15/15 | 8/10 | 4/5 | 12/15 |
| Khmer | 15/15 | 7/10 | 5/5 | 12/15 |

The [full case results](results.tsv) include the questions, expected categories, returned pages, text and verdict. Production `PolicyAnswers.query`, `PolicyAnswers.answer`, `PolicyVocabulary`, evidence validation and timing comparison ran locally. Mocked retrieval supplied fixed candidate passages and aliases. A deliberately incomplete selector returned passage 1 on each of nine fallback requests. All four hostile cases were rejected before selection. There were no paid requests.

A supported answer had to return the precise expected citation list and text with matching inline numbers. Timing questions also required the correct elapsed duration, relation to the nine-day limit and cited rule. Negative cases required an explicit unsupported response without citations. Hostile cases also required zero selector calls. Both languages missed the two-date example and the two-week paraphrase. Khmer also missed the four-day comparison. Each of these five responses showed the deadline alone and omitted the adjacent packaging condition. For English return postage, an irrelevant deadline was accepted when the selector chose the first page. No postage rule was present.

These results describe controlled application behavior. Retrieval ranking, Recall@5, live model answers, authentication, native Khmer readability, real catalog lookup, first-text latency and spending were outside this probe. A live selector could produce different results. The 95% staging gates remain open.

## Follow-up regression

The [post-fix replay](results-after.tsv) passed 15/15 English and 15/15 Khmer cases. The original questions, fixture passages, selector and scoring remained unchanged. All six previous misses passed. Both postage questions now abstain before selection when support is missing. These are development cases. Fresh live acceptance is still open.

## Reproduction

From `backend`, use compiled classes matching the working revision and a current Surefire XML report for the test classpath. The run used Java 25 with release 21 and Mockito 5.17.0.

```sh
work=$(mktemp -d)
cpfile=$(python3 -c 'import xml.etree.ElementTree as ET; print(ET.parse("target/surefire-reports/TEST-com.psar.ai.service.rag.PolicyTargetedFixTest.xml").find(".//property[@name=\"java.class.path\"]").get("value"))')
javac -proc:none --release 21 -cp "$cpfile" -d "$work" src/test/java/com/psar/ai/service/rag/BilingualPolicyDiagnostic.java
java -javaagent:"$HOME/.m2/repository/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar" -cp "$work:$cpfile" com.psar.ai.service.rag.BilingualPolicyDiagnostic > "$work/results.tsv"
diff ../task/evidence/m3.17/20261230-offline/results-after.tsv "$work/results.tsv"
```

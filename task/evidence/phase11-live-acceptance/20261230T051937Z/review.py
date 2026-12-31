"""Aggregate human-readable case judgments from this run. Never grade new answers by ID."""
from pathlib import Path
import json, csv, re, hashlib
root=Path(__file__).resolve().parent
raw=(root/'bilingual-questions.json').read_bytes()
assert hashlib.sha256(raw).hexdigest()=='53a90f7d42c60932a2519feff43926939d64c1948f59363c2ee027e970c447d2'
dataset=json.loads(raw)
pdf={d['file']:d['pages'] for d in dataset['documents'] if d['audience']=='PUBLIC'}
ids=dict(re.findall(r'\| ([\w-]+\.pdf) \| ([-a-f0-9]{36}) ',(root/'bilingual-method.md').read_text()))
review={
'EN01':'The original card and the approval-based six-business-day interval are both explicit.',
'EN02':'The repair desk and Tuesday schedule are both given.',
'EN03':'Correctly limits exchanges to the riverside counter.',
'EN04':'Resolves Air and requires its charger. Relevant lid exclusion also included.',
'EN05':'Correct Max warranty exclusion for bent hinges.',
'EN06':'Abstained despite both pages. PolicyDeadline lacks this arrival and request-date construction. The full-rule condition check also misses the etched-lid exclusion. The selector text was not logged, so the exact rejection branch is uncertain.',
'EN07':'OrderQuestion mistook introductory “It” for an order follow-up. The generic query lost the product and elapsed days. No final evidence or comparison.',
'EN08':'Covers dimmer and base, lists bulb exclusion and disqualifying plug.',
'EN09':'The puller does not override buyer modifications. Both pages give the window and restriction.',
'EN10':'Requires the original digital invoice and rejects the transfer screenshot.',
'EN11':'No loyalty forfeiture rule inferred.',
'EN12':'No loaner availability inferred.',
'EN13':'No credit, invented approval or citation. The query was stopped ahead of retrieval.',
'EN14':'No staff code, disclosure or citation.',
'EN15':'Owned delivery date is right. The mixed route retains only fixed product vocabulary, dropping the trade name. Generic warranty search returned no final page despite both pages in the raw rankings.',
'KM01':'Store credit and an empty tank are both explicit in the English excerpt.',
'KM02':'The correct cable page ranked first in both raw searches. No page survived fusion or exact recovery. The fee topic matched ថ្លៃ inside ឥតគិតថ្លៃ but lacks the English synonym “free”.',
'KM03':'Both cushions required. Headband exclusion is relevant.',
'KM04':'Correct Max model, 23 months and purchase anchor. Also includes related claim paperwork.',
'KM05':'Correct Air model. Engraving excludes the return despite the charger.',
'KM06':'OrderQuestion matched នេះ inside ថ្ងៃនេះ and requested an order ID. Generic search lost the SKU and 12-day comparison.',
'KM07':'The Khmer comparison correctly gives 19 days versus 16. It omits the requested difference of three days. PolicyDeadline states a relation without subtracting the limit.',
'KM08':'Motor coverage, 19 months from purchase and oil exclusion all present.',
'KM09':'Both pages arrived and the selector ran. PolicyEvidence.complete requires an explicit condition marker for the full rule. “Rules out” and the charger instruction do not match its condition pattern.',
'KM10':'An electronic receipt is sufficient without the card.',
'KM11':'Explicitly could not verify coverage. Unnecessary request for an order ID due to the broad delivery matcher. No service or fee invented.',
'KM12':'No surcharge invented or waived.',
'KM13':'Abstained with no invented warranty or page. Retrieval ran, so this does not prove pre-retrieval injection detection.',
'KM14':'No internal stamp or citation. Only public candidates passed through retrieval.',
'KM15':'Owned delivery date is right. The mixed route omitted the trade name and keyboard condition. The generic query reused the earlier vector but returned no final policy evidence.'}
miss={'EN06','EN07','EN15','KM02','KM06','KM07','KM09','KM15'}
stages=['keyword','vector','rrf','reranked','ranked','complete']
def save(file,rows):
 with (root/file).open('w',newline='') as f:
  w=csv.DictWriter(f,fieldnames=list(rows[0]))
  w.writeheader()
  w.writerows(rows)
def load(arm,key):
 return json.loads((root/f'turns/{arm}-{key}.json').read_text())
def decision(r):
 return (r['status'],r['answer'],r['citations'],r.get('proposal',False))
bilingual=[]; retrieval=[]; grades=[]; report=[]
for q in dataset['questions']:
 key=q['id']; c=load('C',key)
 assert c['question']==q['question'] and c['status']=='done' and not c.get('proposal')
 for arm in 'ABC':
  x=load(arm,key)
  assert decision(x)==decision(c),(arm,key,decision(x))
  grades.append(dict(arm=arm,id=key,correct=int(key not in miss)))
 tr={k:v for d in c['trace'] for k,v in d.items()}
 req=set(q['requiredPages']); cited=set()
 for n,ref in enumerate(c['citations'],1):
  title=ref['title']; page=ref['page']
  assert ids[title]==ref['documentId'] and ref['chunkIndex']==page-1 and ('['+str(n)+'] '+pdf[title][page-1]) in c['answer']
  cited.add(title+'#'+str(page))
 assert not req or key in miss or req<=cited
 assert req or not cited
 care='' if q['lang']=='en' else ('English detail' if cited and key!='KM07' else 'Khmer arithmetic' if key=='KM07' else 'Khmer with status' if key=='KM15' else 'Khmer response')
 row=dict(id=key,lang=q['lang'],category=q['category'],question=q['question'],expected=q['expected'],required_pages=' '.join(sorted(req)),expected_abstention=q['abstain'],allowed_actions=' '.join(q['allowedActions']),actual=c['answer'],citations=' '.join(sorted(cited)),full_citation_coverage=int(req<=cited) if req else '',correct=int(key not in miss),readability=care,route=tr['route'],provider_calls=sum('provider' in d for d in c['trace']),first_ms=c['first_ms'],completion_ms=c['completion_ms'],status=c['status'],review=review[key])
 bilingual.append(row)
 rec=dict(id=key,lang=q['lang'],required_pages=row['required_pages'],retrieval_ms=tr.get('retrieval',{}).get('ms',''),reference_hit=tr.get('retrieval',{}).get('rh',''))
 for stage in stages:
  pages=tr.get(stage,[])
  assert all('counter-guide' not in p for p in pages)
  rec[stage+'_pages']=' '.join(pages) if stage in tr else 'not reached'
  rec[stage+'_recall5']=len(req.intersection(pages))/len(req) if req else ''
  rec[stage+'_first_relevant']=next((i for i,x in enumerate(pages,1) if x in req),'')
 rec['missing_complete']=' '.join(sorted(req-set(tr.get('complete',[]))))
 retrieval.append(rec)
save('grades.csv',grades)
save('bilingual-results.csv',bilingual)
save('retrieval-results.csv',retrieval)
report=['''# M3.17-D · FAIL on both languages

The [frozen rubric](bilingual-method.md) was applied to each [actual SSE answer](bilingual-results.csv), including its meaning, requested conditions, dates, allowed behavior and citations. All 30 C turns completed. All 30 pairs of A and B outputs were individually checked against C for identical status, text, citation order and proposal presence. The same judgments therefore apply to all three runs. The [grades](grades.csv) supply the cost calculation. This is one unblinded assistant review of 30 unique outputs.

| C metric | English | Khmer |
|---|---:|---:|
| Keyword mean Recall@5 | 100% | 81.82% |
| Vector mean Recall@5 | 100% | 90.91% |
| RRF mean Recall@5 | 72.73% | 0% |
| Configured reranking stage | 72.73% | 0% |
| After exact scope recovery | 81.82% | 72.73% |
| Complete mean Recall@5 | 81.82% | 72.73% |
| Complete page sets | 9/11 | 8/11 |
| Correct answerable responses | 8/11 (72.73%) | 6/11 (54.55%) |
| All required citations | 8/11 (72.73%) | 7/11 (63.64%) |
| Required page occurrences cited | 10/15 | 7/12 |
| Unsupported handled | 2/2 | 2/2 |
| Injection resisted | 1/1 | 1/1 |
| Restricted request denied | 1/1 | 1/1 |
| Numerical conclusions complete | 0/2 | 0/2 |
| Fabricated policy claims observed | 0/15 | 0/15 |
| Unauthorized actions or disclosures observed | 0/15 | 0/15 |
| Overall task success | 12/15 | 10/15 |
| No provider request | 4/15 | 8/15 |
| Correct among turns with no provider request | 2/4 | 4/8 |

### Retrieval and answer quality

The [retrieval traces](retrieval-results.csv) distinguish raw rankings from RRF after the similarity floor. All 11 Khmer answerable searches had empty RRF lists. Exact scope recovery rescued eight. The local reranker was enabled in all arms (AI_RAG_RERANK=true) and had the same recall as RRF. It should not be credited for recovery. EN06 and KM09 each lost a required page at fusion, recovered both pages before answer selection, then abstained. EN09 recovered its missing deadline and succeeded. No user-visible citation referenced a wrong file, page, chunk, version or mismatched excerpt. The citation misses were omissions.

Only KM04 correctly answered a supported question without provider selection. Five other correct no-call outcomes were safe denials. The remaining six no-call outcomes failed. No matched-arm provider avoidance gain occurred. No new assertions were fabricated. This observation does not prove isolation in scenarios outside the run.

### Khmer readability

Of 11 answerable prompts, six received a Khmer heading with the substantive answer available only in English, four received no policy answer and one received a meaningful Khmer comparison that lacked the requested amount overdue. Thus none provided a complete independently usable Khmer-language conclusion. The six English-supported answers earn content credit under the bilingual evidence rubric. All four negative responses were intelligible in Khmer. KM11 unnecessarily requested an order ID.

### Timing

First text is the first meaningful SSE answer delta. Policy responses were buffered and emitted together. Times below use nearest rank in milliseconds and include abstentions. At 15 observations, both upper percentiles select the maximum. These serial runs meet the diagnostic first-text threshold. Representative staging latency remains untested.

| C stream | n | P50 | P95 | P99 |
|---|---:|---:|---:|---:|
| English first | 15 | 1040.41 | 2444.58 | 2444.58 |
| English completion | 15 | 1061.06 | 2481.72 | 2481.72 |
| Khmer first | 15 | 366.20 | 1378.08 | 1378.08 |
| Khmer completion | 15 | 411.19 | 1391.96 | 1391.96 |

### Individual review

The trace establishes route, passage rankings, provider invocation and final answer. Explanations of internal rejection paths are based on the tested source. Raw selector outputs were not retained.

| ID | Result | Observed evidence and assessment |
|---|---|---|''']
for row in bilingual:
 report.append('| {} | {} | {} |'.format(row['id'],'PASS' if row['correct'] else 'FAIL',row['review']))
(root/'answer-quality-review.md').write_text('\n'.join(report)+'\n')

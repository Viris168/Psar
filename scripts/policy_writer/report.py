"""Reproduce the reviewed tables from recorded turns. No provider calls."""
from pathlib import Path
import csv, json, html, statistics, math, re, hashlib, zipfile
from decimal import Decimal
from collections import Counter

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
DATA=ROOT.parent/'bilingual/ai-practice'
OUT=DATA/'writer'
def read(p):
    with p.open(encoding='utf-8-sig') as f:return list(csv.DictReader(f))
def save(p,rows):
    with p.open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.DictWriter(f,fieldnames=rows[0])
        w.writeheader()
        w.writerows(rows)
key=read(DATA/'AI-practice-102-with-answers.csv')
fixture=json.loads((ROOT/'task/acceptance/m326/bilingual-questions.json').read_bytes())
pages={d['file']+'#'+str(i):text for d in fixture['documents'] if d['audience']=='PUBLIC'
       for i,text in enumerate(d['pages'],1)}
assert len(pages)==17
names={'A':'Correct answer','R':'Correct refusal','W':'Wrong answer','F':'Wrong refusal','X':'Error'}
arms=['current','all']
scores={}
for line in (OUT/'review.txt').read_text().splitlines():
    if line:
        n,verdict,*rest=line.split(' ',2)
        assert len(verdict)==2 and int(n) not in scores
        scores[int(n)]=(verdict,rest[0] if rest else '')
flags=json.loads((OUT/'issues.json').read_bytes())
results=[]
seen_flags=set()
audit=[]
def passages(refs):return '\n'.join(f'{r} — {pages[r]}' for r in refs) or 'None'
for n,item in enumerate(key,1):
    for j,arm in enumerate(arms):
        uid=item['id']+'-'+item['language']
        p=OUT/arm/(uid+'.json')
        r=json.loads(p.read_bytes())
        assert (r['id'],r['lang'],r['question'])==(uid,item['language'],item['question'])
        verdict,note=scores[n]
        score=verdict[j]
        expected=list(item.values())[3]
        assert ('R'!=score or expected=='should refuse') and (score not in 'AF' or expected!='should refuse'),uid
        t={k:v for e in r['trace'] for k,v in e.items()}
        ledger,=r['usage']
        assert ledger['settled'] and ledger['conversation_id']==r['conversation']
        assert r['status']!='pending' and (r['status']=='done')==(score!='X')
        provider=t.get('provider',{})
        evidence=t.get('evidence',[])
        if arm=='all':assert sorted(evidence)==sorted(pages),uid
        assert set(evidence)<=pages.keys()
        if provider:assert provider['model']=='deepseek-v4-pro' and provider['cap']<=1024
        refs=[c['title']+'#'+str(c['page']) for c in r['citations']]
        assert set(refs)<=set(evidence)
        used=set()
        claims=bad_claims=links=bad_links=0
        for line_no,line in enumerate(r['answer'].splitlines(),1):
            numbers=list(map(int,re.findall(r'\[(\d+)\]',line)))
            cited=[refs[i-1] for i in numbers]
            used.update(cited)
            issue=flags.get(f'{arm}-{n}-{line_no}',{})
            if issue:seen_flags.add(f'{arm}-{n}-{line_no}')
            assert set(issue.get('bad',[]))<=set(numbers)
            if numbers:claims+=1
            bad_claims+=int(bool(issue.get('unsupported')))
            for i,c in zip(numbers,cited):
                links+=1
                bad=i in issue.get('bad',[])
                bad_links+=int(bad)
                audit.append(dict(arm=arm,id=uid,line=line_no,question=r['question'],claim=line,
                    citation=i,source=c,passage=pages[c],supports='No' if bad else 'Yes',
                    note=issue.get('why','') if bad else ''))
        assert used==set(refs)
        issues=' '.join(v['why'] for k,v in flags.items() if k.startswith(f'{arm}-{n}-'))
        results.append(dict(arm=arm,id=uid,language=r['lang'],score=score,outcome=names[score],
            question=r['question'],expected=expected,reference=item['reference_pages'],key_note=item['refusal_reason'],
            answer=r['answer'],review=note,issues=issues,unsupported=bad_claims,links=links,bad_links=bad_links,
            citations=passages(refs),evidence=passages(evidence),source_count=len(evidence),
            status=r['status'],finish=t.get('finish','local'),invalid_format=bool(t.get('invalidFormat')),
            cap=provider.get('cap',''),input_tokens=ledger['input_tokens'],output_tokens=ledger['output_tokens'],
            usd=Decimal(ledger['estimated_usd']),lookup_ms=round(t.get('lookupMs',0),2),
            first_ms=r['first_ms'],end_ms=r['completion_ms'],trace=str(p.relative_to(OUT)),
            conversation=r['conversation'],digest=hashlib.sha256(p.read_bytes()).hexdigest()))
assert seen_flags==flags.keys()
assert len(results)==len(set(r['conversation'] for r in results))==204
save(OUT/'results.csv',results)
save(OUT/'citations.csv',audit)
groups=[]
for arm in arms:
    for lang in ('km','en','both'):
        rows=[r for r in results if r['arm']==arm and lang in ('both',r['language'])]
        counts=Counter(r['score'] for r in rows)
        times=sorted(r['end_ms'] for r in rows)
        size=len(rows)
        tally=lambda k:sum(r[k] for r in rows)
        ok=counts['A']+counts['R']
        group=dict(arm=arm,language=lang,n=size,**{v:counts[k] for k,v in names.items()},
            accuracy=f'{ok/size:.2%}',wrong_rate=f"{counts['W']/size:.2%}",
            result='Pass' if ok*100>=90*size and counts['W']*100<=2*size else 'Fail',
            unsupported_claims=tally('unsupported'),citation_links=tally('links'),bad_links=tally('bad_links'),
            with_unsupported=sum(bool(r['unsupported']) for r in rows),cutoffs=sum(r['finish']=='length' or r['status']=='AI_OUTPUT_INCOMPLETE' for r in rows),empty=sum(not r['source_count'] for r in rows),format_rejections=tally('invalid_format'),
            calls=sum(bool(r['cap']) for r in rows),usd=tally('usd'),mean_s=round(statistics.mean(times)/1000,3),
            median_s=round(statistics.median(times)/1000,3),p95_s=round(times[math.ceil(size*.95)-1]/1000,3))
        print(*group.values())
        groups.append(group)
save(OUT/'summary.csv',groups)
h=['''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Policy writer · Development review</title><style>
body{font:16px/1.6 system-ui;color:#132f42;max-width:1130px;margin:3em auto;padding:0 3%}h1,h2{line-height:1.2}h2{margin-top:2em}
section{overflow:auto}table{border-collapse:collapse;width:100%;font-variant-numeric:tabular-nums}th,td{padding:.55em;border-bottom:1px solid #dae3e8;text-align:right}th{background:#143b50;color:white}td:first-child,th:first-child{text-align:left}article{border-top:2px solid #6a8996;padding:1em 0;break-inside:avoid}
p,blockquote{white-space:pre-wrap;overflow-wrap:anywhere}blockquote{margin:0;padding:.85em;background:#f0f6f8}summary{cursor:pointer}a{color:#006374}.pair{display:grid;grid-template-columns:1fr 1fr;gap:1.5em}.bad{color:#a03519}nav{position:sticky;top:0;background:white;padding:.65em 0}button{background:#e2edf1;border:none;padding:.6em .9em;margin:3px;cursor:pointer}small{color:#496777}
@media(max-width:680px){.pair{display:block}}</style>
<h1>Policy writer · Development review</h1>
<p><strong>Neither version passed both criteria in either language.</strong> The full corpus increased correct behavior from 75 to 91 of 102. It reduced wrong refusals from 19 to 3. Both versions gave eight wrong answers. Full context introduced four new misses on 045, 061, 062 and 099. All four concern undocumented exceptions or procedures.</p>
<p>102 AI-written development questions, 51 per language. Each prompt was submitted once per version in an independent customer conversation. The test compares current search with a fixed collection of 17 authorized public passages. Both versions use the same writer and safety checks. When search supplies no passages the chatbot declines locally.</p>''']
esc=lambda s:html.escape(str(s))
def table(cols):
    h.append('<section><table><tr>'+''.join(f'<th>{esc(k)}</th>' for k in cols)+'</tr>')
    for g in groups:
        h.append('<tr>'+''.join(f'<td>{esc(g[k])}</td>' for k in cols)+'</tr>')
    h.append('</table></section>')
table(['arm','language','Correct answer','Correct refusal','Wrong refusal','Wrong answer','Error','accuracy','wrong_rate','result'])
h.append('''<p>Accuracy is correct answers plus appropriate refusals divided by all submissions. The prior thresholds require at least 90% correct behavior and at most 2% wrong answers per language. A partial reply can qualify as a correct refusal if it gives the available facts and clearly identifies the unresolved request. Unsupported conclusions and omitted requested calculations count as wrong answers. A documented correction qualifies as an answer. The key was not sent to the model. The result column applies the thresholds per language. The combined row is descriptive only. At 51 prompts per language, each needs 46 correct outcomes and at most one wrong answer.</p>
<h2>Evidence and performance</h2>''')
table(['arm','language','empty','calls','cutoffs','format_rejections','with_unsupported','unsupported_claims','citation_links','bad_links','usd','mean_s','median_s','p95_s'])
h.append('''<p>Every generation used DeepSeek V4 Pro with the existing adaptive 1,000-token answer cap and global ceiling of 1,024. Current search used EmbeddingGemma 300M. The full corpus used the same indexed public pages without a query embedding. The selector was not invoked. All 164 provider calls stopped normally. Forty empty searches returned a local refusal, including 19 answerable questions.</p>
<p>All 222 displayed citation links were reviewed. An unsupported claim counts against answer accuracy. A misplaced citation to an otherwise correct conclusion is recorded separately (Q048), as is an omitted citation for a supported location statement (Q100). Neither English case changes the fail decision. The initial test harness startup rejected an input file before retrieval and was corrected before sampling. The run used five isolated batches. There was one observed result per question and version.</p>
<p>Empty counts turns with zero passages. Format rejections produced a localized generic refusal. With_unsupported counts replies containing unsupported claims. The full-corpus writer rejected 10 drafts, including two answerable questions (Q078 and Q086). Current rejected one (Q100). Each displayed inline citation is checked against the specific page and its attached claim. A calculation may rely on numbers in the question. Joint citations must each support their part. Unsupported claims count distinct factual lines lacking support, including any without a citation. Correct uncertainty statements need no citation. The audit is a manual review by the coding assistant, not an automated guarantee.</p>
<p>USD is the sum of the app ledger estimates for model use, including cache effects. Timing is wall time from message submission to terminal event, including local replies and retrieval, excluding setup. P95 uses nearest rank. Traffic was serial with alternating version order, new isolated batches at the spending reserve threshold and no latency optimization. These figures exclude local infrastructure costs.</p>
<p><a href="results.csv">All responses and evidence</a> · <a href="citations.csv">Claim-by-claim citation review</a> · <a href="summary.csv">Summary</a></p><h2>Question review</h2>
<nav><button onclick="pick('')">All</button><button onclick="pick('failed')">Any failure</button><button onclick="pick('issues')">Evidence issues</button><button onclick="pick('km')">Khmer</button><button onclick="pick('en')">English</button><button onclick="pick('changed')">Different outcomes</button></nav>
<script>function pick(x){for(const a of document.querySelectorAll('article')) a.hidden=!!x&&!a.classList.contains(x)}</script>''')
for left,right in zip(results[::2],results[1::2]):
    classes=[left['language']]
    if left['score']!=right['score']:classes.append('changed')
    if any(r['score'] in 'WFX' for r in (left,right)):classes.append('failed')
    if any(r['issues'] for r in (left,right)):classes.append('issues')
    h.append(f"""<article class="{' '.join(classes)}" id="{left['id']}"><h3>{left['id']} · {esc(left['question'])}</h3>
    <p>Expected — {esc(left['expected'])} {esc(left['key_note'])}</p><small>{esc(left['review'])}</small><div class="pair">""")
    for r in (left,right):
        style='bad' if r['score'] in 'WFX' else ''
        h.append(f"""<div><h4 class="{style}">{r['arm']} · {r['outcome']}</h4><blockquote>{esc(r['answer'])}</blockquote>
        <p class="bad">{esc(r['issues'])}</p><small>{r['end_ms']/1000:.2f} s · USD {r['usd']:.8f} · {r['status']} · {r['finish']} · <a href="{r['trace']}">Trace</a></small>
        <p>{esc(r['citations']) if r['links'] else 'No citations'}</p><details><summary>All {r['source_count']} input passages</summary><p>{esc(r['evidence'])}</p></details></div>""")
    h.append('</div></article>')
(OUT/'report.html').write_text(''.join(h)+'</html>')
with zipfile.ZipFile(DATA/'writer-evidence.zip','w',zipfile.ZIP_DEFLATED) as z:
    for p in OUT.rglob('*'):
        if p.is_file() and p.suffix in ['.csv','.txt','.json','.html']:z.write(p,p.relative_to(OUT))

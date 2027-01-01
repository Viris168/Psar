"""Render a paired development audit without making provider calls."""
from pathlib import Path
import csv, json, statistics, math, re, zipfile, html
from collections import Counter
from decimal import Decimal

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
DATA=ROOT.parent/'bilingual/ai-practice'
D=DATA/'writer-v2'
def read(p):
    with p.open(encoding='utf-8-sig') as f:return list(csv.DictReader(f))
def save(name,rows):
    with (D/name).open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.DictWriter(f,fieldnames=rows[0]);w.writeheader();w.writerows(rows)
old={r['id']:r for r in read(DATA/'writer/results.csv') if r['arm']=='all'}
sources=json.loads((ROOT/'task/acceptance/m326/bilingual-questions.json').read_bytes())
pages={d['file']+'#'+str(n):text for d in sources['documents'] if d['audience']=='PUBLIC'
       for n,text in enumerate(d['pages'],1)}
names={'A':'Correct answer','F':'Wrong refusal','R':'Correct refusal','W':'Wrong answer','X':'Error'}
def quality(k):return 2 if k in 'AR' else 1 if k=='F' else 0
review={}
for line in (D/'review.txt').read_text().splitlines():
    i,s,*note=line.split(' ',2)
    assert len(s)==2 and int(i) not in review
    review[int(i)]=(s,note[0] if note else '')
# Each exception maps a draft line to unsupported policy claims and/or bad citations.
issues=json.loads((D/'issues.json').read_text())
seen=set()
audit=[];rows=[];summary=[];cases=[]
def strip_refs(line):return re.sub(r'(?: \[\d+\])+$','',line)
for f in sorted((D/'paired').glob('*.json')):
    r=json.loads(f.read_bytes())
    uid=r['id'];n=int(uid[:3]);prev=old[uid]
    assert r['question']==prev['question'] and r['status']!='pending'
    t={k:v for e in r['trace'] for k,v in e.items()}
    assert sorted(t['evidence'])==sorted(pages) and len(pages)==17
    for e in r['trace']:
        if 'provider' in e:assert e['provider']==dict(model='deepseek-v4-pro',cap=1000)
    usage=r['usage']
    assert all(u['settled'] and u['conversation_id']==r['conversation'] for u in usage)
    assert len(usage)==sum('provider' in e for e in r['trace'])
    finishes=[e['finish'] for e in r['trace'] if 'finish' in e]
    verified=t.get('before',{'text':r['answer'],'citations':[]})
    before=verified['text'];after=r['answer']
    score,why=review[n]
    delta=t.get('checkedMs',t.get('writerMs',0))-t.get('writerMs',0)
    # Both readiness times omit transport when the internal milestones exist.
    writer_ms=t.get('writerMs',r['completion_ms'])
    checked_ms=t.get('checkedMs',r['completion_ms'])
    if len(usage)==1:checked_ms=writer_ms
    scores=prev['score']+score
    changes=[]
    for a,b,label in [(0,1,'Original to writer'),(0,2,'Original to checked'),(1,2,'Writer to checked')]:
        if quality(scores[a])>quality(scores[b]):changes.append(label)
    if int(prev["bad_links"]) < sum(len(v.get("bad",[])) for k,v in issues.items() if k.startswith(str(n)+"-")):
        why+=" Writer has more incorrect citation links than the original."
    pair=[]
    for j,(arm,answer,cites,ms) in enumerate([('Writer',before,verified['citations'],writer_ms),
                                            ('Checked',after,r['citations'],checked_ms)]):
        refs=[c['title']+'#'+str(c['page']) for c in cites]
        assert set(refs)<=set(pages)
        lines=before.splitlines()
        evidence=[];bad=unsupported=missing=0
        used=set()
        for idx,line in enumerate(answer.splitlines(),1):
            claim=strip_refs(line)
            nums=[int(k) for k in re.findall(r'\[(\d+)\]',line)]
            src=[refs[k-1] for k in nums]
            used.update(src)
            pos=next((i for i,l in enumerate(lines,1) if strip_refs(l)==claim),0) if j else idx
            tag=f'{n}-{pos}'
            issue=issues.get(tag,{})
            if issue:seen.add(tag)
            unsupported+=int(issue.get('unsupported',False))
            missing+=int(issue.get('missing',False))
            if not j:assert set(issue.get('bad',[]))<=set(src),tag
            for num,ref in zip(nums,src):
                ok=ref not in issue.get('bad',[])
                bad+=int(not ok)
                audit.append(dict(id=uid,version=arm,claim=claim,number=num,source=ref,passage=pages[ref],
                                  supported='Yes' if ok else 'No',note=issue.get('why','') if not ok else ''))
                evidence.append(f'[{num}] {ref} — {pages[ref]}')
        assert used==set(refs)
        s=score[j]
        assert s in ('RWX' if prev['expected']=='should refuse' else 'AFWX'),(uid,s)
        u=usage[:j+1]
        pair.append(dict(id=uid,language=r['lang'],version=arm,outcome=names[s],score=s,
            original=prev['outcome'],regression=' / '.join(changes),question=r['question'],expected=prev['expected'],
            key_note=prev['key_note'],original_answer=prev['answer'],answer=answer,reason=why,
            evidence='\n'.join(dict.fromkeys(evidence)),links=len(evidence),bad_links=bad,unsupported=unsupported,
            missing_citation=missing,format_rejected=bool(t.get('invalidFormat')),checker_rejected=bool(j and t.get('invalidVerdict')),
            calls=len(u),usd=sum(Decimal(x['estimated_usd']) for x in u),ready_ms=round(ms,3),
            end_ms=round(r['completion_ms'],3) if j else '',finish=','.join(finishes[:j+1]),
            cutoff='length' in finishes[:j+1] or (r['status']=='AI_OUTPUT_INCOMPLETE' and len(usage)<=j+1),
            status=r['status'] if j else 'draft',input_tokens=sum(x['input_tokens'] for x in u),
            output_tokens=sum(x['output_tokens'] for x in u),draft=t.get('draft',''),verdict=t.get('verdict',''),
            conversation=r['conversation'],trace='paired/'+f.name))
    rows+=pair
    cases.append(pair)
assert len(cases)==len(set(x['conversation'] for x in rows))==len(review)==102
assert seen==set(issues)
save('answers.csv',rows);save('audit.csv',audit)
save('regressions.csv',[r for r in rows if r['regression']])
for arm in ('Writer','Checked'):
    for lang in ('km','en','both'):
        g=[r for r in rows if r['version']==arm and lang in (r['language'],'both')]
        tally=lambda k:sum(r[k] for r in g)
        c=Counter(r['score'] for r in g)
        n=len(g);good=c['A']+c['R']
        ms=sorted(r['ready_ms'] for r in g)
        d=dict(version=arm,language=lang,n=n,**{names[k]:c[k] for k in 'ARFWX'},
               accuracy=f'{good/n:.2%}',wrong_rate=f"{c['W']/n:.2%}",
               result='Pass' if 100*good>=90*n and 100*c['W']<=2*n else 'Fail',
               unsupported=tally('unsupported'),links=tally('links'),bad_links=tally('bad_links'),
               missing=tally('missing_citation'),calls=tally('calls'),usd=tally('usd'),
               mean=round(statistics.mean(ms)/1000,3),median=round(statistics.median(ms)/1000,3),
               p95=round(ms[math.ceil(.95*n)-1]/1000,3),cutoffs=tally('cutoff'),
               format_rejections=tally('format_rejected'),verdict_rejections=tally('checker_rejected'))
        print(*d.values());summary.append(d)
save('summary.csv',summary)
esc=lambda s:html.escape(str(s))
h=['''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Policy writer · Paired verification</title><style>
body{font:16px/1.65 system-ui;color:#16334b;max-width:1150px;margin:32px auto;padding:0 3%}h1,h2{line-height:1.25}a{color:#006372}section{overflow:auto}table{border-collapse:collapse;width:100%;font-variant-numeric:tabular-nums}td,th{padding:8px;border-bottom:1px solid #cedadf;text-align:right}th{background:#143a52;color:white}td:first-child,th:first-child{text-align:left}article{border-top:2px solid #7493a4;break-inside:avoid;padding:16px 0}pre,p,blockquote{white-space:pre-wrap;overflow-wrap:anywhere}blockquote,pre{margin:.5em 0;background:#edf5f7;padding:.8em;font:inherit}summary{cursor:pointer}small{color:#496777}nav{position:sticky;top:0;background:white;padding:9px 0}button{border:0;padding:.7em;cursor:pointer;margin:3px;background:#e2edf1}.pair{display:grid;grid-template-columns:1fr 1fr;gap:1em}.bad{color:#a03013}@media(max-width:700px){.pair{display:block}}</style>
<h1>All 17 passages · Writer and checker</h1>
<p>102 AI development prompts, 51 in each language. Both scores use the exact same draft. Only the checked result is emitted in the test session. Each claim is checked against the public pages with the same DeepSeek V4 Pro model. An invalid draft is blocked before checking. The model never receives the answer key.</p>''']
def table(fields):
    h.append('<section><table><tr>'+''.join('<th>'+esc(k)+'</th>' for k in fields)+'</tr>')
    for d in summary:
        h.append('<tr>'+''.join('<td>'+esc(d[k])+'</td>' for k in fields)+'</tr>')
    h.append('</table></section>')
table(['version','language','Correct answer','Correct refusal','Wrong refusal','Wrong answer','Error','accuracy','wrong_rate','result'])
h.append('''<p>Correct behavior includes correct refusals. A correct partial answer must identify unresolved facts. An unsupported assertion, contradiction or missing calculation is a wrong answer. A generic refusal may match the key but gives less guidance than a specific explanation. Pass marks apply separately to each language, requiring at least 46 correct results and at most one wrong answer. The combined row is descriptive.</p>
<h2>Evidence, cost and time</h2>''')
table(['version','language','unsupported','links','bad_links','missing','calls','usd','mean','median','p95','cutoffs','format_rejections','verdict_rejections'])
h.append('''<p>Unsupported counts factual lines without adequate evidence. Links count individual inline citations. Each citation was reviewed in the context of the customer's facts and other jointly cited pages. Missing counts facts with support in the corpus but no required inline citation. These judgments are a manual audit by the coding assistant. A correct abstention needs no citation.</p>
<p>Times are seconds to an answer ready for display within the same turn. The checked time includes generation, separate metering, the second model call and validation. Times exclude shared request setup and final delivery, except on a blocked draft where the same end time is used for both. P95 uses nearest rank. USD is estimated from settled ledger rows with cache effects. The writer column is the first call alone, already included in the checked total. The earlier baseline was an independent run, so changes from it may include model variation.</p>
<p><a href="answers.csv">All results</a> · <a href="audit.csv">Citation audit</a> · <a href="regressions.csv">Regressions</a> · <a href="summary.csv">Totals</a> · <a href="../writer-reproduction/raw.html">Original-prompt replays</a></p>
<h2>Format and evidence checks</h2>
<p>All ten previously affected questions produced valid drafts in the new run. The ten original drafts were discarded. Two format failures reproduced on fresh samples from the old prompt, and the revised parser accepted all ten captures offline.</p>
<p>Five different prompts triggered local refusals during the measured run. Q008 used [?] for uncertainty. Q018 ended with an uncited conclusion. Q029 mixed an English fact into a Khmer answer. Q062 and Q080 echoed all 17 passages and exceeded the five-source limit. A subsequent offline change accepts Q008 with no new provider calls. The other four remain blocked. The measured scores have not been revised.</p>
<p>The checker left unsupported statements on Q021 and Q024. It removed the unsupported printout claim on Q064. The writer supplied incorrect citation links on Q021, Q040 (two), Q064, Q065 and Q090. The checker left one on Q021. See the citation audit for the associated text.</p>
<h2>Regressions</h2><p>A regression means correct to incorrect, or a wrong refusal becoming a wrong answer. The checker comparison uses paired observations. Each original comparison uses the prior all-passages version.</p>''')
for tag in ['Writer to checked','Original to writer','Original to checked']:
    ids=[x['id'] for x,y in cases if tag in x['regression']]
    h.append(f'<p><b>{tag} ({len(ids)})</b> '+', '.join(f'<a href="#{k}">{k}</a>' for k in ids)+'</p>')
h.append('''<p>At unchanged scores the checker added a generic caveat or replaced a detailed explanation with generic uncertainty on Q023, Q043, Q044, Q046, Q048, Q049, Q050, Q056, Q060, Q077, Q088, Q094 and Q098. Check the Text changed filter for all edits, including removals of correct but optional details.</p>
<nav><button onclick="pick('')">All</button><button onclick="pick('worse')">Any regression</button><button onclick="pick('checker')">Worse with checker</button><button onclick="pick('failed')">Any failure</button><button onclick="pick('format')">Format issues</button><button onclick="pick('changed')">Text changed</button><button onclick="pick('km')">Khmer</button><button onclick="pick('en')">English</button></nav>
<script>function pick(k){for(const a of document.querySelectorAll('article'))a.hidden=k&&!a.classList.contains(k)}window.onhashchange=()=>{pick('');document.getElementById(location.hash.slice(1))?.scrollIntoView()}</script>''')
for x,y in cases:
    cls=[x['language']]
    if x['regression']:cls.append('worse')
    if 'Writer to checked' in x['regression']:cls.append('checker')
    if any(r['score'] in 'WFX' for r in (x,y)):cls.append('failed')
    if x['format_rejected'] or y['checker_rejected']:cls.append('format')
    if x['answer']!=y['answer']:cls.append('changed')
    h.append(f"""<article id="{x['id']}" class="{' '.join(cls)}" style="scroll-margin:85px"><h3>{x['id']} · {esc(x['question'])}</h3><p>Expected — {esc(x['expected'])} {esc(x['key_note'])}</p>
    <b class="bad">{esc(x['regression'])}</b><p>{esc(x['reason'])}</p><div class="pair">""")
    for r in [x,y]:
        style='bad' if r['score'] in 'WFX' else ''
        h.append(f"""<div><b class="{style}">{r['version']} · {r['outcome']}</b>
        <blockquote>{esc(r['answer'])}</blockquote><small>{r['ready_ms']/1000:.3f} s · USD {r['usd']:.8f} · {r['links']} citation links</small>
        <p>{esc(r['evidence'])}</p></div>""")
    h.append(f"""</div><details><summary>Raw model outputs and prior version · {x['original']}</summary>
    Writer<pre>{esc(x['draft'])}</pre>Checker<pre>{esc(y['verdict'] or 'No call')}</pre>
    Previous answer<pre>{esc(x['original_answer'])}</pre><a href="{x['trace']}">Trace</a></details></article>""")
(D/'report.html').write_text(''.join(h)+'</html>')
with zipfile.ZipFile(DATA/'paired-evidence.zip','w',zipfile.ZIP_DEFLATED) as z:
    for folder in (D,DATA/'writer-reproduction'):
        for file in folder.rglob('*'):
            if file.is_file():z.write(file,file.relative_to(DATA))
    z.write(DATA/'AI-practice-102-with-answers.csv','key.csv')
    z.write(DATA.parent/'final-prep/owner-reference.md','public-policies.md')

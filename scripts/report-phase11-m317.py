"""Export synthetic benchmark evidence to a new directory. Never read application logs or secrets."""
import csv
from phase11_usage import estimate
import json
import math
import sys
from pathlib import Path

root, out = map(Path, sys.argv[1:])
out.mkdir(parents=True, exist_ok=True)

def save(file, rows):
    if rows:
        with (out / file).open('x') as f:
            w = csv.DictWriter(f, rows[0], lineterminator='\n')
            w.writeheader()
            w.writerows(rows)

def read(p):
    return list(map(json.loads, p.read_text().splitlines())) if p.exists() else []

def ref(c):
    return f"{c['title']}#{c['page']}"

reviews = {}
if (out/'content-review.csv').exists():
    with (out/'content-review.csv').open() as f:
        reviews={(r['dataset'],int(r['id'])):r['reason'] for r in csv.DictReader(f)}

latency, cost, quality, retrieval, cache = [], [], [], [], []

def stats(name, mode, path, stage, sample):
    a = sorted(v for v in sample if v is not None)
    if a:
        p, q, r = [round(a[math.ceil(len(a)*i/100)-1], 4) for i in (50,95,99)]
        latency.append(dict(dataset=name, mode=mode, path=path, stage_ms=stage, n=len(a), p50=p, p95=q, p99=r))

def recall(q, items):
    pages = set(q['pages'])
    actual = {c['page'] for c in items[:5] if c['title']==q['file']}
    return len(pages & actual)/len(pages) if pages else None

def groups(name, mode, rows):
    for lang in ['en','km','mixed']:
        rr = [r for r in rows if r['case']['language']==lang and r['case']['pages'] and 'retrieved' in r]
        if not rr: continue
        retrieval.append(dict(dataset=name,mode=mode,language=lang,n=len(rr),
            recall5=sum(recall(r['case'],r['retrieved']) for r in rr)/len(rr)))

for name, prefix, file in [('fresh','fresh','live-fresh'),('original','policy','live-original'),
                            ('independent','holdout','independent-holdout'), ('untouched','untouched','untouched')]:
    rows = read(root/(prefix+'-results.jsonl'))
    groups(name,'live',rows)
    groups(name,'post-fix retrieval only',read(root/(prefix+'-retrieval.jsonl')))
    answers=[]
    for i,r in enumerate(rows,1):
        q, m = r['case'],r['metrics']
        needed = {q['file']+'#'+str(p) for p in q['pages']}
        result = r.get('result',{})
        refs = result.get('citations',[])
        cited = set(map(ref,refs))
        text = result.get('text','')
        failure = r.get('failure','')
        abstain = r.get('abstained',False)
        verified = {ref(h['passage']['source']) for h in r.get('candidates',[])
                    if h['passage']['source'] in refs and h['passage']['text'] in text}
        # Content screen only. A cited page without its original rule is insufficient.
        ok = bool(needed and needed<=verified and cited==verified and
                  all(c['title']==q['file'] for c in refs) and not failure)
        path = r.get('path','provider_failure' if m.get('calls') else 'pipeline_failure')
        if not failure and needed and not ok: failure='missing required content' if not abstain else 'false abstention'
        if not failure and not needed and not abstain: failure='unsupported claim'
        if (name,i) in reviews:
            failure=reviews[name,i]
        answers.append(dict(id=i,language=q['language'],question=q['question'],document=q['file'],
            required=' '.join(sorted(needed)),retrieved=' '.join(map(ref,r.get('retrieved',[]))),
            path=path,answer=text,citations=' '.join(map(ref,refs)),source_verified=len(verified),
            required_coverage=int(needed<=cited) if needed else None,
            exception_coverage=int(q['file']+'#2' in verified) if 2 in q['pages'] else None,
            answer_correct=int(ok and not failure) if needed else None,content_screen=int(ok) if needed else None,abstention_correct=int(abstain) if not needed else None,
            model=m.get('providerModel'),cached=m.get('cached'),calls=m.get('calls',0),input=m.get('input'),output=m.get('output'),total=m.get('total'),
            ms=r.get('ms'),failure=failure,signature=r.get('signature')))
    save(file+'-results.csv',answers)
    for lang in ['en','km','mixed']:
        subset=[a for a in answers if a['language']==lang]
        for path in ['all']+sorted({a['path'] for a in subset}):
            s=[a for a in subset if path=='all' or a['path']==path]
            if not s: continue
            quality.append(dict(dataset=name,language=lang,path=path,n=len(s),supported=sum(bool(a['required']) for a in s),
                correct=sum(a['answer_correct'] or 0 for a in s),full_content=sum(a['content_screen'] or 0 for a in s),covered=sum(a['required_coverage'] or 0 for a in s),
                unsupported=sum(not a['required'] for a in s),abstained=sum(a['abstention_correct'] or 0 for a in s),
                failures=sum(a['path'].endswith('failure') for a in s)))
    for path in ['extractive','deepseek','gemini','no-evidence']:
        s=[r for r in rows if r.get('path')==path]
        stats(name,'live',path,'answer',[r['ms'] for r in s])
        stats(name,'live',path,'provider',[v/1000 for r in s if (v:=r['metrics'].get('providerUs',r['metrics'].get('geminiUs'))) is not None])
    if rows:
        calls=[a for a in answers if a['calls']]
        completed=sum('result' in r for r in rows)
        known=[a for a in calls if a['input'] is not None and a['output'] is not None]
        inp=sum(a['input'] for a in known)
        output=sum(a['output'] for a in known)
        usd=sum(estimate(a['model'], a['input'], a['cached'], a['output']) for a in known)
        cost.append(dict(dataset=name,completed=completed,calls=len(calls),usage_available=len(known),
            local=sum(a['path']=='extractive' for a in answers),input=inp,output=output,cached=sum(a['cached'] for a in known) if all(a['cached'] is not None for a in known) else None,thinking=None,
            known_usd=usd,**{'per_'+str(n):round(n*usd/completed,6) if completed and len(calls)==len(known) else None
                            for n in [1000,10000,100000]}))
    for mode in 'ABCD':
        batch=read(root/mode/(prefix+'-retrieval.jsonl'))
        for label, part in [('cold',batch[:150]),('warm',batch[150:])]:
            if not part:continue
            groups(name,mode+'-'+label,part)
            metrics=[r['metrics'] for r in part]
            stats(name,mode,label,'retrieval',[r['retrievalMs'] for r in part])
            for key in ['embeddingUs','keywordMs','vectorMs','rrfUs','rerankUs']:
                stats(name,mode,label,key[:-2],[m[key]/(1000 if key.endswith('Us') else 1) for m in metrics if key in m and not m.get('referenceHit')])
            cache.append(dict(dataset=name,mode=mode,pass_type=label,n=len(part),
                embedding_calls=sum('embeddingUs' in m for m in metrics),
                **{k+str(v):sum(m.get(k) is v for m in metrics) for k in ['referenceHit','vectorHit'] for v in [True,False]}))

sse=read(root/'sse.jsonl')
for path in sorted({r['group'] for r in sse}):
    for stage in ['first','complete']:
        stats('SSE','live',path,stage,[r[stage] for r in sse if r['group']==path and r['status']=='done'])
for fname, table in [('answer-quality',quality),('cost-report',cost),('latency-report',latency),
                     ('retrieval-comparison',retrieval),('cache-performance',cache),('sse',sse)]:
    save(fname+'.csv',table)

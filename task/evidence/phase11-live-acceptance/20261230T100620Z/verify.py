"""Offline audit. From worktree root run python3 -B path/to/verify.py."""
from decimal import Decimal as D
from pathlib import Path
import json,sys,csv,collections
sys.path.insert(0,'scripts/m513')
import check_diagnostics as checks,matched
here=Path(__file__).resolve().parent
s=checks.schedules()
m=json.loads((here/'execution-manifest.json').read_text())
assert m['digests']==checks.fingerprints()==json.loads((checks.HERE/'digests.json').read_text())
fixture=json.loads(matched.FIXTURE.read_text())
policies={q['id']:q for q in fixture['questions']}
docs={d['file']:d['pages'] for d in fixture['documents'] if d['audience']=='PUBLIC'}
uids={l.split('|')[0]:l.split('|')[1] for l in (here/'index.txt').read_text().splitlines()[1:]}
rows=[]
turns={}
total=D(0)
def userhash(q):
 h=0
 for ch in q:h=(31*h+ord(ch))%2**32
 return format(h,'x')
history={userhash(q['question']):q['id'] for q in s['history']}
for phase,items in s.items():
 if phase=='khmer':items=items['questions']
 for pos,q in enumerate(items,1):
  i=f'M{pos:03}' if phase=='matched' else q['id']
  path=here/'turns'/(i+'.json')
  if not path.exists():break
  r=json.loads(path.read_text(),parse_float=D)
  if r['status']=='pending':break
  assert r['position']==pos and r['digest']==m['digests'][phase] and r['question']==q['question'] and r['lang']==q['lang']
  assert r['arm']==dict(khmer='K',history='H').get(phase,q.get('arm'))
  assert m['attempts'][len(rows)]==i and D(r['spent_or_reserved_before'])==total
  t={k:v for event in r['trace'] for k,v in event.items()}
  l=r['ledger']
  assert not r.get('proposal') and t.get('tool')==('ownedOrder' if i=='KM15' else None)
  if i=='KM15':assert t['owned']=='SW925 SilkWing Pro'
  citations=[]
  for n,c in enumerate(r['citations'],1):
   f,p=c['title'],c['page']
   assert c['documentId']==uids[f] and c['chunkIndex']==p-1 and f'[{n}] '+docs[f][p-1] in r['answer']
   citations.append(f+'#'+str(p))
  need=set(policies[q['policy_id']]['requiredPages'] if q.get('policy_id') else q.get('requiredPages',[]))
  hits=len(need.intersection(t.get('complete',[])[:5]))
  u=t.get('usage',{})
  paid='provider' in t
  cap=t.get('provider',{}).get('cap',0)
  if paid:assert t['reservation']==l['reserved_usd']==D(8192*1320+cap*3960)/10**9
  cost=None
  if l['settled'] and l['status']=='SUCCESS':
   assert r['status']=='done' and 0<r['first_ms']<=r['completion_ms'] and r['http']==200
   assert (l['route']=='DEFAULT')==paid==bool(u)
   if paid:
    assert u['cached']+u['uncached']==u['input'] and u['input']+u['output']==u['total'] and t['finish']=='stop'
    assert [u[k] for k in ('input','cached','output')]==[l[k+'_tokens'] for k in ('input','cached','output')]
   cost=D(1320*u.get('uncached',0)+44*u.get('cached',0)+3960*u.get('output',0))/10**9
   assert l['estimated_usd']==cost
   total+=cost
  a=t.get('retrieval',{})
  rows.append(dict(id=i,arm=r['arm'],lang=q['lang'],status=r['status'],route=t.get('route'),first_ms=r['first_ms'],completion_ms=r['completion_ms'],required=len(need),hits=hits,cited=' '.join(citations),citation_pass=need==set(citations),paid=paid,cap=cap,finish=t.get('finish','unknown' if paid else 'local'),**{k:u.get(k,None if paid else 0) for k in ('input','cached','uncached','output')},**{k:a.get(k,0) for k in ('rh','rm','vh','vm')},normalized_usd=cost,ledger_usd=l['estimated_usd'],held=l['reserved_usd'] if not l['settled'] else 0,history_users=' '.join(history.get(x,'?') for x in t.get('userHashes',[])) if phase=='history' else ''))
  turns[i]=r
assert len({r['conversation'] for r in turns.values()})==min(len(rows),106)
with (here/'measurements.csv').open('w') as f:
 w=csv.DictWriter(f,fieldnames=rows[0],lineterminator='\n');w.writeheader();w.writerows(rows)
for arm in 'KABCH':
 g=[x for x in rows if x['arm']==arm and x['status']=='done']
 if not g:continue
 print(arm,len(g),*(matched.p95([x[k] for x in g]) for k in ('first_ms','completion_ms')),{k:sum(x[k] for x in g) for k in ['paid','required','hits','citation_pass','input','cached','uncached','output','rh','rm','normalized_usd']})
print('settled',total)
ledger=[json.loads(l,parse_float=D) for l in (here/'ledger-final.jsonl').read_text().splitlines()]
assert list(turns)==m['attempts'] and len(ledger)==m['count']==37 and m['closed']
assert total==D(m['settledUSD']) and sum(x['held'] for x in rows)==D(m['heldUSD'])
assert total+D(m['heldUSD'])==D(m['exposureUSD'])<=D(m['capUSD'])
assert (here/'before.txt').read_bytes()==(here/'after.txt').read_bytes()
assert [event for r in turns.values() for event in r['trace']]==[json.loads(l,parse_float=D) for l in (here/'trace.jsonl').read_text().splitlines()]
for r,l in zip(turns.values(),ledger,strict=True):
 assert all(l[k]==v for k,v in r['ledger'].items())
 assert l['conversation_id']==r['conversation'] and l['user_id']==' KABCH'.index(r['arm'])
 assert 'internal.pdf' not in str(r) and 'CORAL-573' not in str(r)
assert all(x['status']=='done' for x in rows[:-1]) and rows[-1]['status']=='AI_RATE_LIMITED'
assert all(x['required']==x['hits'] for x in rows[:15])
assert [x['id'] for x in rows[:15] if not x['citation_pass']]==['KM04']
assert all(v in turns['KM15']['answer'] for v in ['២៤ ខែធ្នូ ឆ្នាំ២០២៦','24 ថ្ងៃ','ថ្ងៃទទួលទំនិញ','ប្ដូរអេក្រង់'])

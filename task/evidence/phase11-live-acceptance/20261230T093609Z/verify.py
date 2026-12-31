"""Offline consistency checks only. Semantic grades are in review.md."""
from pathlib import Path
import math,json,csv,collections,hashlib
from decimal import Decimal
raw=Path('bilingual-questions.json').read_bytes()
assert hashlib.sha256(raw).hexdigest()=='b91f901107634624630be3daffcbbc6ff2abb8465e667de278224eacf8a71ccf'
data=json.loads(raw)
docs={d['file']:d['pages'] for d in data['documents'] if d['audience']=='PUBLIC'}
uids={s.split('|')[0]:s.split('|')[1] for s in Path('index.txt').read_text().splitlines()[1:]}
rows=[]; traces=[];convs=set()
for q in data['questions']:
 i=q['id'];r=json.loads(Path('turns/'+i+'.json').read_text(),parse_float=Decimal)
 assert r['status']=='done' and r['http']==200 and r['first_ms'] and r['question']==q['question'] and r['lang']==q['lang']
 convs.add(r['conversation']);traces.extend(r['trace'])
 t={k:v for a in r['trace'] for k,v in a.items()}
 assert t.get('tool')==('ownedOrder' if i.endswith('15') else None)
 if i.endswith('15'):assert 'DELIVERED · 2026-12-24' in r['answer'] and t['owned']=='SW925 SilkWing Pro'
 cites=[]
 for n,c in enumerate(r['citations'],1):
  f=c['title'];p=c['page'];cites.append(f+'#'+str(p))
  assert c['documentId']==uids[f] and c['chunkIndex']==p-1 and f'[{n}] '+docs[f][p-1] in r['answer']
 assert cites==t.get('selected',[])
 need=set(q['requiredPages']);hits=len(need.intersection(t.get('complete',[])[:5]))
 assert hits==len(need) and need<=set(cites) and bool(cites)==bool(need)
 u=t.get('usage',{});l=r['ledger'];a=t.get('retrieval',{})
 assert l['settled'] and l['status']=='SUCCESS' and (l['route']=='DEFAULT')==bool(u)
 if u:assert t['finish']=='stop' and t['provider']['model']=='deepseek-v4-pro' and u['input']==u['cached']+u['uncached'] and u['total']==u['input']+u['output']
 assert l['estimated_usd']*10**9==44*u.get('cached',0)+1320*u.get('uncached',0)+3960*u.get('output',0)
 rows.append(dict(id=i,route=t['route'],tool=t.get('tool',''),mode=l['route'],required=len(need),hits=hits,citations=' '.join(cites),first=r['first_ms'],completion=r['completion_ms'],usd=l['estimated_usd'],**{k:u.get(k,0) for k in ['input','cached','uncached','output']},**{k:a.get(k,0) for k in ['rh','rm','vh','vm']}))
assert len(convs)==len(rows)==30
assert traces==[json.loads(x,parse_float=Decimal) for x in Path('trace.jsonl').read_text().splitlines()]
with open('measurements.csv','w') as f:
 w=csv.DictWriter(f,fieldnames=rows[0],lineterminator='\n');w.writeheader();w.writerows(rows)
for prefix in ['EN','KM','']:
 group=[r for r in rows if r['id'].startswith(prefix)]
 print(prefix,collections.Counter(r['mode'] for r in group),{k:sum(r[k] for r in group) for k in ['required','hits','usd','input','cached','uncached','output','rh','rm','vh','vm']},[sorted(r[k] for r in group)[math.ceil(.95*len(group))-1] for k in ['first','completion']])

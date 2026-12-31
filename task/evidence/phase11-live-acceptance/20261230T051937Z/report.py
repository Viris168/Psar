from pathlib import Path
from decimal import Decimal as D
import csv, json,math,collections
root=Path(__file__).resolve().parent
def save(name,rows):
    with (root/(name+'.csv')).open('w') as f:
        w=csv.DictWriter(f,fieldnames=list(rows[0]));w.writeheader();w.writerows(rows)
def pct(a,b):return round(D(100)*a/b,3) if b else ''
def latency(vals):
    v=sorted(x for x in vals if x is not None)
    return dict(n=len(v),**{'p%d_ms'%p:v[math.ceil(len(v)*p/100)-1] if v else '' for p in (50,95,99)})
grades={}
if (root/'grades.csv').exists():
    grades={(r['arm'],r['id']):int(r['correct']) for r in csv.DictReader((root/'grades.csv').open())}
rows=[]; cache=[]; costs=[]; times=[]
for file in sorted((root/'turns').glob('*.json')):
    row=json.loads(file.read_text(),parse_float=D)
    if row['status']=='pending':continue
    a=row['arm']; i=row['id']; tr={k:v for t in row['trace'] for k,v in t.items()}; l=row['ledger'] or {}
    provider='provider' in tr; u=tr.get('usage',{}); r=tr.get('retrieval',{})
    known=isinstance(u.get('cached'),int) and isinstance(u.get('uncached'),int)
    if u and known:
        assert u['input']==u['cached']+u['uncached'] and u['total']==u['input']+u['output']
        peak=(u['uncached']*D('1.32')+u['cached']*D('.044')+u['output']*D('3.96'))/1000000
        if l.get('settled'):assert peak==l['estimated_usd']
    else:peak=None if provider else D(0)
    assert '04:00'<=row['utc'][11:16]<'06:00'
    rows.append(dict(group='multi' if i.startswith('MT') else a,id=i,lang=row['lang'],status=row['status'],route=tr.get('route'),
        provider=int(provider),cap=tr.get('provider',{}).get('cap'),finish=tr.get('finish'),messages=tr.get('messageCount'),
        prompt=u.get('input'),hits=u.get('cached') if known else None,misses=u.get('uncached') if known else None,
        unknown_cache=int(provider and not known),output=u.get('output'),total=u.get('total'),peak_usd=peak,
        held_peak_usd=l.get("reserved_usd") if not l.get("settled") else 0,offpeak_usd=peak/2 if peak is not None else None,first_ms=row['first_ms'],completion_ms=row['completion_ms'],
        retrieval_ms=r.get('ms'),vh=r.get('vh'),vm=r.get('vm'),rh=r.get('rh'),rm=r.get('rm'),correct=grades.get((a,i))))
save('turn-measurements',rows)
for group in ['A','B','C','multi','all']:
    g=[r for r in rows if group=='all' or r['group']==group]
    if not g:continue
    def total(k):return sum(x[k] or 0 for x in g)
    graded=all(x['correct'] is not None for x in g)
    unknown=sum(r['peak_usd'] is None for r in g)
    cost=total('offpeak_usd')
    correct=total('correct') if graded else None
    costs.append(dict(group=group,n=len(g),done=sum(r['status']=='done' for r in g),provider_calls=total('provider'),
        provider_failures=sum(r['provider'] and r['status']!='done' for r in g),unknown_charges=unknown,held_peak_usd=total('held_peak_usd'),
        social_bypass=sum(r['route']=='social' for r in g),prompt=total('prompt'),cached=total('hits'),uncached=total('misses'),
        unknown_cache=total('unknown_cache'),output=total('output'),total=total('total'),peak_usd=total('peak_usd'),offpeak_usd=cost,
        correct=correct,offpeak_per_correct=round(cost/correct,10) if correct and not unknown else None))
    cache.append(dict(group=group,n=len(g),calls=total('provider'),cached_tokens=total('hits'),miss_tokens=total('misses'),
        unknown_calls=total('unknown_cache'),provider_hit_pct=pct(total('hits'),total('hits')+total('misses')),
        vector_hits=total('vh'),vector_misses=total('vm'),reference_hits=total('rh'),reference_misses=total('rm')))
    for lang in ('both','en','km'):
        for key in ('first_ms','completion_ms'):
            vals=[r[key] for r in g if r['status']!='done' and lang in ('both',r['lang'])]
            if vals: times.append(dict(group=group,lang=lang,metric='failed_'+key,**latency(vals)))
        s=[r for r in g if r['lang']==lang or lang=='both']
        for k in ['first_ms','completion_ms','retrieval_ms','cold','warm']:
            v=[r['retrieval_ms'] for r in s if r['vm' if k=='cold' else 'rh']] if k in ('cold','warm') else [r[k] for r in s if r['status']=='done']
            if any(x is not None for x in v):times.append(dict(group=group,lang=lang,metric=k,**latency(v)))
    print(group,collections.Counter(r['cap'] for r in g),collections.Counter(r['route'] for r in g))
save('cache-results',cache);save('cost-comparison',costs);save('latency-results',times)
if len(costs)==5:
    for i,j in [(0,1),(1,2),(0,2)]:
        a,b=costs[i],costs[j]
        print(a['group'],b['group'],pct(a['offpeak_usd']-b['offpeak_usd'],a['offpeak_usd']))

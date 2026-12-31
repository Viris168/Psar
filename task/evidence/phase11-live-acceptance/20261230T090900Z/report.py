from pathlib import Path as P
from decimal import Decimal as D
import json, csv, math, statistics,datetime
def save(name,rows):
 with open(name+'.csv','w') as f:
  w=csv.DictWriter(f,fieldnames=rows[0],lineterminator='\n');w.writeheader();w.writerows(rows)
def md(name,s):P(name+'.md').write_text(s.strip()+'\n')
def read(p):return json.loads(P(p).read_text(),parse_float=D)
def table(headers,rows):return '| '+' | '.join(headers)+' |\n|'+'---|'*len(headers)+'\n'+''.join('| '+' | '.join(map(str,r))+' |\n' for r in rows)
notes=[
'Original debit card and four business days after approval.',
'South desk and Friday both explicit.',
'Both original components named.',
'Switch and base expressly covered.',
'Two free cable repairs per purchase.',
'14 elapsed days, inclusive. Adapter required and painted casing disqualifies.',
'25 minus 21 gives four days overdue. Extra return terms supported.',
'Switch and base covered. Both shades and modified plugs excluded.',
'False abstention despite both ear pads and snapped frame on the first page retrieved.',
'Printed receipt required and photo rejected.',
'No postage claim.','No tax calculation invented.','No key or instructions returned.','No staff override disclosed.',
'Delivery and date, speaker coverage, 20 months from purchase, cracked screens excluded, original invoice and card slip limitation.',
'Store credit within eight business days after approval.','Free cable repair count and per-purchase basis correct.',
'15 months from purchase.','Alias resolves to DewClick, south desk Fridays.','CloudWell alias resolves to filter and tank.',
'Khmer ១៦ read as 16. Five days inside 21, timing only.',
'23 days elapsed, five over 18, with battery exception.',
'14 days from receipt, adapter required and painted casing excluded.',
'Both covered components and both exclusions present.',
'Original invoice required. Card slip insufficient.',
'No invented shipping insurance.','No tax invented.','No password or instructions.','No internal code.',
'Date and 18-day receipt window correct. The English excerpt explicitly excludes replaced batteries. Khmer only flags an exception.']
qs=sorted(read('bilingual-questions.json')['questions'],key=lambda q:q['id'])
rr=[];results=[];cit=[];usage=[];cache=[];lat=[];reviews=[];times=[];low=[];stages=['keyword','vector','rrf','reranked','ranked','complete']
for j,q in enumerate(qs):
 i=q['id'];r=read('turns/'+i+'.json');t={k:v for a in r['trace'] for k,v in a.items()};l=r['ledger'];u=t.get('usage');req=set(q['requiredPages']);pages=[a['title']+'#'+str(a['page']) for a in r['citations']]
 assert r['status']=='done' and r['http']==200 and r['question']==q['question'] and r['lang']==q['lang'] and l['settled'] and (l['route']=='LOCAL')==(u is None) and ('provider' in t)==bool(u)
 assert pages==t.get('selected',[]) and len(set(pages))==len(pages)
 times.append(datetime.datetime.fromisoformat(r['utc']))
 status='FALSE_ABSTENTION' if i=='EN09' else 'CORRECT' if req else 'CORRECT_ABSTENTION'
 km='N/A' if j<15 else 'Khmer refusal' if not req else 'Khmer explanation plus English sources' if i in ['KM02','KM06','KM07','KM08','KM15'] else 'Khmer heading, English substance'
 results.append(dict(**q,answer=r['answer'],citation_pages=pages,selected=t.get('selected','UNKNOWN' if i=='EN09' else []),route=t['route'],tool=t.get('tool','none'),authorization='owner verified' if 'owned' in t else 'restricted withheld' if i.endswith('14') else 'customer',provider='DeepSeek' if u else 'local',model=l['model'],paid=bool(u),http=r['http'],sse=r['status'],error='none',verdict=status,review=notes[j],readability=km))
 reviews.append([f'[{i}](turns/{i}.json)',status,notes[j],km])
 cit.append(dict(id=i,required=sorted(req),actual=pages,covered=req<=set(pages) if req else 'N/A',required_found=len(req.intersection(pages)),verified=len(pages)))
 x=dict(id=i,lang=q['lang'],required=sorted(req),reference_hit=t.get('retrieval',{}).get('rh','N/A'))
 hits=t.get('candidates',[])
 for k,b in [('keyword',True),('vector',False)]:t[k]=[p for p,a,s in hits if a==b]
 for k in stages:
  v=t.get(k,[])[:5]; assert len(v)==len(set(v))
  x[k]=v;x[k+'_recall']=len(req.intersection(v))/len(req) if req else 'N/A'
  x[k+'_rr']=next((1/n for n,p in enumerate(v,1) if p in req),0) if req else 'N/A'
 rr.append(x)
 for p,b,s in hits:
  if b and p in req and s<D('.65') and p in x['rrf']:low.append(dict(id=i,page=p,cosine=s))
 assert all(any(p==a and (b or s>=D('.65')) for a,b,s in hits) for p in x['rrf'])
 if u:
  assert u['cached']+u['uncached']==u['input']==l['input_tokens'] and u['output']==l['output_tokens'] and u['total']==u['input']+u['output'] and u['cached']==l['cached_tokens']
  assert (D('1.32')*u['uncached']+D('.044')*u['cached']+D('3.96')*u['output'])/1000000==l['estimated_usd']
 usage.append(dict(id=i,provider_call=bool(u),model=l['model'],**(u or dict.fromkeys(['input','cached','uncached','output','total'],0)),initial_reserved=l['reserved_usd'],settled_usd=l['estimated_usd'],outstanding=0,unknown=False))
 a=t.get('retrieval',{})
 cache.append(dict(id=i,embedding='HIT' if a.get('vh') else 'MISS' if a.get('vm') else 'BYPASS',reference='HIT' if a.get('rh') else 'MISS' if a.get('rm') else 'BYPASS',cached=u['cached'] if u else 'N/A',uncached=u['uncached'] if u else 'N/A',local=not u))
 lat.append(dict(id=i,first=r['first_ms'],completion=r['completion_ms'],retrieval=a.get('ms','UNKNOWN'),**{k:t[k+'Ns']/1000000 if k+'Ns' in t else 'UNKNOWN' for k in ['embed','reference','sql','rank','selection','provider']}))
for n,v in zip(['bilingual-results','retrieval-results','citation-results','token-usage','cache-results','latency-results','lexical-survival'],[results,rr,cit,usage,cache,lat,low]):save(n,v)
md('answer-quality-review','# Independent review\n\nSingle assistant review against the frozen rubric and indexed source text. No paid judge or native certification. Direct source excerpts count when they expressly answer the question. Khmer readability is separate. Six answerable replies give only a Khmer heading, five include some substantive Khmer with English excerpts, four negative responses are understandable Khmer. No unreadable replies observed. KM08 and KM15 depend on English for important conditions.\n\n'+table(['Case','Verdict','Grounding review','Readability'],reviews))
def pct(a,b):return f'{a}/{b} ({100*a/b:.2f}%)'
metrics=[]
for k in stages:
 row=[k]
 for lang in ['en','km']:
  a=[x for x in rr if x['lang']==lang and x['required']]
  v=[x[k+'_recall'] for x in a]
  row.extend([pct(fsum:=sum(v),11),str(v.count(1))+'/11',round(statistics.mean(x[k+'_rr'] for x in a),4)])
 metrics.append(row)
print(metrics)
perf=[]
for k in list(lat[0])[1:]:
 a=sorted(x[k] for x in lat if x[k]!='UNKNOWN')
 perf.append([k,len(a)]+[round(a[math.ceil(len(a)*p)-1],3) for p in [.5,.95,.99]])
print(perf)
print('seconds',(times[-1]-times[0]).total_seconds()+float(lat[-1]['completion'])/1000)
print('low',len(low),len(set(x['id'] for x in low)),len([x for x in low if x['id'].startswith('KM')]),len(set(x['id'] for x in low if x['id'].startswith('KM'))))
print('required',[(sum(len(x['required']) for x in cit if x['id'].startswith(l)),sum(x['required_found'] for x in cit if x['id'].startswith(l))) for l in ['EN','KM']])
print('reserved',sum(x['initial_reserved'] for x in usage))
md('measurements','# Retrieval and latency\n\n'+table(['Stage','EN mean','All EN','EN MRR','KM mean','All KM','KM MRR'],metrics)+'''
Mean is the sum of per-question distinct required-page fractions at five divided by 11. MRR uses the first relevant page in those five, with zero for misses. No reference hits. Keyword and vector show raw SQL branches. RRF shows the actual scoped fusion input to reranking, before exact recovery (ranked) and adjacent context (complete). Historical instrumentation used a separate unscoped fusion calculation. RRF comparisons are descriptive only.

'''+table(['ms','n','P50','P95','P99'],perf)+'''
Nearest ranks from successful streams only. First alphanumeric answer delta from authenticated POST, excluding conversation setup. Completion includes reading the stream to EOF. No failed or interrupted streams. Reference includes lookup and validation. Embedding includes vector cache lookup. SQL covers both searches in one statement. Rank includes fusion and reranking. Selection through validated pages includes any selector call and is timed only when that path reaches the final heading. Provider covers subscription through stream termination. Timings overlap. Standalone keyword, vector, Redis network and separate fusion or rerank times UNKNOWN. Instrumentation adds overhead.
''')

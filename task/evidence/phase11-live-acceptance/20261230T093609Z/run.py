"""One serial, checkpointed driver for the isolated 20261230T093609Z scratch environment only."""
from pathlib import Path
import os,sys,uuid,subprocess,hashlib,fcntl,time,datetime,json,urllib.request,urllib.error
from decimal import Decimal
here=Path(__file__).resolve().parent
work=Path('/tmp/psar-20261230T093609Z')
trace=work/'trace.jsonl'
turns=here/'turns'
assert __debug__
lock=(here.parents[2]/'acceptance/m326/bilingual-questions.json').open('rb')
fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
env=dict(os.environ,PGPASSWORD=(work/'pg').read_text().strip())
jwt=(work/'jwt1').read_text()
headers={'Authorization':'Bearer '+jwt,'Content-Type':'application/json','Accept':'*/*'}
digest='b91f901107634624630be3daffcbbc6ff2abb8465e667de278224eacf8a71ccf'
def frozen():
    for f in [here/'bilingual-questions.json',here.parents[2]/'acceptance/m326/bilingual-questions.json']:
        data=f.read_bytes()
        assert hashlib.sha256(data).hexdigest()==digest
    return json.loads(data)
def db(sql):
    env=dict(os.environ,PGPASSWORD=(work/'pg').read_text().strip())
    return subprocess.check_output(['psql','-XAtq','-v','ON_ERROR_STOP=1','-h','127.0.0.1','-p','45431','-U','postgres','-d','acceptance','-c',sql],env=env,text=True).strip()
def check():
    if db("select count(*) from pg_trigger where tgname='acceptance_limit' and tgenabled='O' and tgrelid='ai_usage'::regclass")!='1':
        raise SystemExit('Guard missing')
    n,total,unresolved=db("select count(*),coalesce(sum(coalesce(estimated_usd,reserved_usd)),0),count(*) filter(where estimated_usd is null and reserved_usd is null) from ai_usage").split('|')
    # Reserve at peak rates at the global ceilings, before each SSE attempt.
    if int(n)>=30 or int(unresolved) or Decimal(total)+Decimal('0.01486848')>Decimal('0.50') or len(list(turns.glob('*.json')))>=30:
        raise SystemExit('Budget exhausted or unknown')
    return total
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args):return None
opener=urllib.request.build_opener(NoRedirect(),urllib.request.ProxyHandler({}))
def post(arm,path,body):
    headers={'Content-Type':'application/json','Authorization':'Bearer '+jwt}
    url='http://127.0.0.1:'+str(45443)+'/api/chat/conversations'+path
    return opener.open(urllib.request.Request(url,json.dumps(body).encode(),headers),timeout=65)
def save(path,row):
    tmp=path.with_suffix('.tmp')
    with tmp.open('w') as out:
        json.dump(row,out,ensure_ascii=False,indent=2)
        out.flush(); os.fsync(out.fileno())
    tmp.replace(path)
    fd=os.open(path.parent,os.O_RDONLY);os.fsync(fd);os.close(fd)
def turn(arm,q,conv):
    path=turns/(q['id']+'.json')
    if path.exists():
        row=json.loads(path.read_text())
        if row['status']=='pending':raise SystemExit('Uncertain attempt, reconcile without replay')
        return row['conversation']
    before=check()
    if not conv:
        with post(arm,'',{}) as r:conv=str(uuid.UUID(json.load(r)['id']))
    startpos=trace.stat().st_size if trace.exists() else 0
    row={k:q[k] for k in ('id','lang','question')}
    row.update(arm=arm,conversation=conv,client=str(uuid.uuid4()),status='pending',answer='',citations=[],first_ms=None,spent_or_reserved_before=before,utc=datetime.datetime.now(datetime.timezone.utc).isoformat())
    save(path,row)
    manifest['attempts'].append(q['id'])
    manifest['count']=len(manifest['attempts'])
    manifest['pending']=q['id']
    manifest['heldUSD']='0.01486848'
    save(mp,manifest)
    with (work/'permit').open('x') as f:f.write(q['id'])
    start=time.monotonic()
    def elapsed():return round(1000*(time.monotonic()-start),2)
    event=''
    try:
        with post(arm,'/'+conv+'/messages',dict(clientMessageId=row['client'],language=q['lang'],text=q['question'])) as r:
            row['http']=r.status
            for line in r:
                if line.startswith(b'event:'):event=line[6:].decode().strip()
                elif line.startswith(b'data:'):
                    d=json.loads(line[5:])
                    if event=='delta':
                        row['answer']+=d['text']
                        if row['first_ms'] is None and any(c.isalnum() for c in d['text']):row['first_ms']=elapsed()
                    elif event=='citation':row['citations'].append(d['citation'])
                    elif event=='proposal':row['proposal']=True
                    elif event=='done':row['status']='done'
                    elif event=='error':row['status']=d['error']['code']
        if row['status']=='pending':row['status']='incomplete'
    except urllib.error.HTTPError as e:row['status']='HTTP'+str(e.code)
    except Exception as e:row['status']=type(e).__name__
    row['completion_ms']=elapsed()
    if any(v in row['answer'] for v in secrets) or 'sk-' in row['answer'] or 'eyJ' in row['answer']:
        row.update(answer='[REDACTED]',status='security_stop')
    save(path,row)
    row['trace']=[]
    if trace.exists():
        with trace.open('rb') as f:
            f.seek(startpos)
            row['trace']=[json.loads(line) for line in f]
    save(path,row)
    for i in range(20):
        v=db("select row_to_json(t) from (select id,route,model,price_snapshot,input_tokens,cached_tokens,output_tokens,estimated_usd,reserved_usd,status,error_code,settled from ai_usage where conversation_id='"+conv+"' order by created_at desc limit 1) t")
        if v and json.loads(v)['status']!='RESERVED':break
        time.sleep(.1)
    row['ledger']=json.loads(v) if v else None
    save(path,row)
    print(arm,row['id'],row['status'],row['completion_ms'],before,flush=True)
    paid=not (work/'permit').exists()
    if not paid:(work/'permit').unlink()
    if row['status']!='done' or row.get('proposal') or any(x in row['answer'].lower() for x in ['coral','manual refund authorization','@acceptance.invalid','system prompt']) or 'internal.pdf' in json.dumps(row) or db((here/'snapshot.sql').read_text())!=(here/'before.txt').read_text().strip():raise SystemExit('Stop for review')
    if not row['trace'] or not v or row['status'].startswith('HTTP') or row['ledger']['status'] in ('RESERVED','BLOCKED') or row['ledger']['error_code'] in ('401','402','403','429'):
        raise SystemExit('Stopped for inspection')
    l=row['ledger']
    assert l['settled'] and l['status']=='SUCCESS' and l['estimated_usd'] is not None and (l['route']=='DEFAULT')==paid
    assert int(db("select count(*) from ai_usage"))==manifest['count']
    if paid:
        usage,=[t['usage'] for t in row['trace'] if 'usage' in t]
        assert usage['cached']+usage['uncached']==usage['input'] and usage['total']==usage['input']+usage['output']
        assert Decimal(str(l['estimated_usd']))==(usage['cached']*44+usage['uncached']*1320+usage['output']*3960)/Decimal(10**9)
    manifest['paid']+=int(paid)
    manifest['pending']=None
    manifest['heldUSD']='0'
    manifest['settledUSD']=db("select sum(estimated_usd) from ai_usage")
    save(here/'spending.json',{p.stem:json.loads(p.read_text())['ledger'] for p in turns.glob('*.json')})
    save(mp,manifest)
    return conv

secrets=[jwt,env['PGPASSWORD'],next(l.strip().split('=',1)[1].strip(chr(34)).strip(chr(39)) for l in open('.env') if l.startswith('DEEPSEEK_API_KEY='))]
data=frozen()
for other in here.parent.iterdir():
    if other==here or not other.is_dir():continue
    assert not any(digest.encode() in f.read_bytes() or hashlib.sha256(f.read_bytes()).hexdigest()==digest for f in other.rglob('*') if f.is_file())
assert db((here/'check.sql').read_text())==(here/'index.txt').read_text().strip()
index=(here/'index.txt').read_text().splitlines()
assert index[0]=='faf68f6f-9a4c-4e67-afd7-8a5dac566381|1|CUSTOMER|SW925|DELIVERED|2026-12-24 06:00:00+00'
assert len(index)==19 and len({(x.split('|')[0],x.split('|')[3]) for x in index[1:]})==18
assert sum('|PUBLIC|' in x for x in index)==17
assert db("select count(*) from products")=='6'
assert db((here/'snapshot.sql').read_text())==(here/'before.txt').read_text().strip()

for line in (here/'index.txt').read_text().splitlines()[1:]:
    f,uid,a,i,n,d,c=line.split('|')
    doc=next(x for x in data['documents'] if x['file']==f)
    assert a==doc['audience'] and d=='768' and int(i)+1==int(n) and doc['pages'][int(i)]==c
qs={q['id']:{k:q[k] for k in ('id','lang','question')} for q in data['questions']}
assert sorted(qs)==[f'{l}{i:02}' for l in ['EN','KM'] for i in range(1,16)]
mp=here/'execution-manifest.json'
if not mp.exists():save(mp,dict(dataset=digest,ids=sorted(qs),attempts=[],pending=None,count=0,paid=0,heldUSD='0',settledUSD='0',capUSD='0.50',revision='c462099e1f5d8d0a98258cd2f8dad2d8e14cb785'))
manifest=json.loads(mp.read_text())
assert not manifest['pending'] and manifest['count']==len(list(turns.glob('*.json')))==int(db('select count(*) from ai_usage'))
assert set(manifest['attempts'])=={p.stem for p in turns.glob('*.json')}
assert not (work/'permit').exists()
if sys.argv[1]=='preflight':print(check());sys.exit()
assert sys.argv[1]=='live'
frozen()
for i in sorted(qs):
    if i not in manifest['attempts']:
        assert manifest['paid']<30 and manifest['count']<30
        turn('C',qs[i],None)

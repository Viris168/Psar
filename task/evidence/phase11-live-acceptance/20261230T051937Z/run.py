"""One serial, checkpointed driver for the isolated 20261230T051937Z scratch environment only."""
from pathlib import Path
import os,sys,uuid,subprocess,hashlib,fcntl,time,datetime,json,urllib.request,urllib.error
from decimal import Decimal
here=Path(__file__).resolve().parent
work=Path('/tmp/psar051937')
trace=Path('/tmp/psar-20261230T051937Z/trace.jsonl')
turns=here/'turns'
turns.mkdir(exist_ok=True)
lock=(work/'run.lock').open('a')
fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
dataset=(here/'bilingual-questions.json').read_bytes()
if hashlib.sha256(dataset).hexdigest()!='53a90f7d42c60932a2519feff43926939d64c1948f59363c2ee027e970c447d2':
    raise SystemExit('Dataset changed')
conversation=[
('en','Which RiverKite laptops can I buy?'),
('km','ខ្ញុំមានថវិកា ៩០០ ដុល្លារ។ ម៉ូដែលណាខ្លះសមនឹងថវិកានេះ?'),
('km','ប្រៀបធៀប RiverKite Air និង RiverKite Max តាមតម្លៃ។'),
('en','How much of that budget would the cheaper one leave me?'),
('km','តើពាក្យ warranty មានន័យដូចម្តេច?'),
('en','What is the warranty period for RK934?'),
('km','តើការធានា RK934 គ្របដណ្ដប់លើត្រចៀកអេក្រង់កោងដែរទេ?'),
('en','What are the return conditions for RK831?'),
('en','What is the warranty period for RK934?'),
('km','តើខ្ញុំត្រូវមានឯកសារអ្វីដើម្បីទាមទារការធានា RK934?'),
('en','What are the return conditions for RK831?'),
('km','បើខ្ញុំទិញ RiverKite Air តើនៅសល់ប៉ុន្មានពីថវិកា ៩០០ ដុល្លារ?')]
def db(sql):
    env=dict(os.environ,PGPASSWORD=(work/'pg').read_text().strip())
    return subprocess.check_output(['psql','-XAtq','-v','ON_ERROR_STOP=1','-h','127.0.0.1','-p','45231','-U','postgres','-d','acceptance','-c',sql],env=env,text=True).strip()
def check():
    if db("select count(*) from pg_trigger where tgname='acceptance_limit' and tgenabled='O' and tgrelid='ai_usage'::regclass")!='1':
        raise SystemExit('Guard missing')
    n,total,unresolved=db("select count(*),coalesce(sum(coalesce(estimated_usd,reserved_usd)),0),count(*) filter(where estimated_usd is null and reserved_usd is null) from ai_usage").split('|')
    # Reserve at peak rates at the global ceilings, before each SSE attempt.
    if int(n)>=102 or int(unresolved) or Decimal(total)+Decimal('0.01486848')>Decimal('0.50') or len(list(turns.glob('*.json')))>=102:
        raise SystemExit('Budget exhausted or unknown')
    return total
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args):return None
opener=urllib.request.build_opener(NoRedirect(),urllib.request.ProxyHandler({}))
def post(arm,path,body):
    headers={'Content-Type':'application/json','Authorization':'Bearer '+(work/'token').read_text().strip()}
    url='http://127.0.0.1:'+str(45241+'ABC'.index(arm))+'/api/chat/conversations'+path
    return opener.open(urllib.request.Request(url,json.dumps(body).encode(),headers),timeout=65)
def save(path,row):
    tmp=path.with_suffix('.tmp')
    with tmp.open('w') as out:
        json.dump(row,out,ensure_ascii=False,indent=2)
        out.flush(); os.fsync(out.fileno())
    tmp.replace(path)
def turn(arm,q,conv):
    path=turns/(arm+'-'+q['id']+'.json')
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
    start=time.monotonic()
    def elapsed():return round(1000*(time.monotonic()-start),2)
    event=''
    try:
        with post(arm,'/'+conv+'/messages',dict(clientMessageId=row['client'],language=q['lang'],text=q['question'])) as r:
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
    if not row['trace'] or not v or row['status'].startswith('HTTP') or row['ledger']['status'] in ('RESERVED','BLOCKED') or row['ledger']['error_code'] in ('401','402','403','429'):
        raise SystemExit('Stopped for inspection')
    return conv
for arm in sys.argv[1:]:
    if arm=='multi':
        conv=None
        for n,(lang,text) in enumerate(conversation,1):conv=turn('C',dict(id='MT%02d'%n,lang=lang,question=text),conv)
    elif arm in ('A','B','C'):
        for q in json.loads(dataset)['questions']:turn(arm,q,None)
    elif arm=='preflight':print('used or reserved',check())
    else:raise ValueError('arm')

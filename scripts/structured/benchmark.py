import sys,concurrent.futures
from pathlib import Path
sys.path.insert(0,str(Path('scripts/policy_writer').resolve()))
from run import *
source=DATA/'AI-practice-102-with-answers.csv'
assert hashlib.sha256(source.read_bytes()).hexdigest()=='b55a96da4618e432bb3aed6f65f638acafcb0d787d838a6a191eac2565b64dcd'
with source.open(encoding='utf-8-sig') as f: prompts=[(r['id'],r['language'],r['question']) for r in csv.DictReader(f)]
assert len(prompts)==102
out=DATA/'structured'
out.mkdir(exist_ok=True)
cfg=config()
live.preflight();live.check_images(cfg)
def cache_fixture_vectors(base):
    """Reuse only identical fixture inputs from this temporary build and pinned local model."""
    file=base/'Seed.java'
    impl="""new PolicyEmbeddings(ai,m) {
      @Override public float[] embed(String text) {
        try {
          Path dir=Path.of("..","vector-cache");
          Files.createDirectories(dir);
          String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
              .digest((ai.embeddingModel()+"\\n"+text).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
          Path path=dir.resolve(hash);
          try(var channel=java.nio.channels.FileChannel.open(dir.resolve("lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
              var lock=channel.lock()) {
            if(Files.exists(path)) return m.readValue(path.toFile(),float[].class);
            float[] vector=super.embed(text);
            Path tmp=Files.createTempFile(dir,"vec",".tmp");
            m.writeValue(tmp.toFile(),vector);
            Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE);
            return vector;
          }
        } catch(Exception e){throw new IllegalStateException(e);}
      }
    }"""
    insert(base,'Seed','new PolicyEmbeddings(ai,m)',impl)
    cp=str(base/'classes')+':'+(base/'cp').read_text()
    subprocess.run(['javac','-proc:none','-cp',cp,'-d',base/'classes',file],check=True)

def worker(num):
    folder=out/str(num)
    folder.mkdir(exist_ok=True)
    offset=(num-1)*34
    todo=[]
    for i,l,q in prompts[offset:]+prompts[:offset]:
        key=i+'-'+l
        p=folder/(key+'.json')
        if p.exists():
            r=json.loads(p.read_bytes())
            require(r['status']!='pending' and len(r['usage'])in (1,2) and all(u['settled'] for u in r['usage']) and r['question']==q,'review incomplete record')
        else:todo.append((key,q,l,1+(int(i)-1)%5))
    if not todo:
        if num==1:ready.set()
        return
    if num>1:ready.wait(timeout=240)
    time.sleep(5*(num-1))
    retries=3
    while todo:
        with ExitStack() as stack:
            w=Path(stack.enter_context(tempfile.TemporaryDirectory(dir=root)))
            shutil.copytree(base/'classes',w/'classes')
            (w/'cp').write_text((base/'cp').read_text())
            c=DevCluster(stack,w,cfg)
            try:c.start()
            except subprocess.CalledProcessError as e:
                if e.cmd[-1]!='com.psar.ai.service.rag.Seed':raise
                print('seed failed',num,flush=True)
                if not retries:raise
                retries-=1
                continue
            ready.set()
            c.out=folder
            settings=json.loads((w/'C/checked.json').read_bytes())
            old=json.loads((LAB/'regression20/settings.json').read_bytes())
            require(all(settings[k]==v for k,v in old.items() if k!='memory.redis-port'),'settings')
            (folder/f'settings{len(todo)}.json').write_text(json.dumps(settings,indent=2))
            retries=3
            while todo:
                rows=c.ledger()
                if check(rows)+2*live.MAX_CALL>c.cap or len(rows)+2>117:break
                key,q,l,actor=todo[0]
                (w/'C/question').write_text(chr(10).join(('paired',l,q)))
                turn(c,key,q,l,actor)
                r=json.loads((folder/(key+'.json')).read_bytes())
                require(len(r['usage'])==sum('provider' in e for e in r['trace']) and not any('verdict' in e for e in r['trace']),'single call')
                todo.pop(0)
    print('FINISHED',num,flush=True)
with tempfile.TemporaryDirectory(prefix='repeat-') as root:
    base=Path(root)/'build'
    base.mkdir()
    build(base)
    cache_fixture_vectors(base)
    experiment=ROOT/'scripts/structured'
    shutil.copyfile(experiment/'PolicyWriter.java',base/'PolicyWriter.java')
    shutil.copyfile(experiment/'rules.tsv',base/'classes/rules.tsv')
    cp=str(base/'classes')+':'+(base/'cp').read_text()
    subprocess.run(['javac','-proc:none','-cp',cp,'-d',base/'classes',base/'PolicyWriter.java',experiment/'RuleChecks.java'],check=True)
    subprocess.run(['java','-cp',cp,'com.psar.ai.service.rag.RuleChecks'],check=True)
    assert (base/'PolicyWriter.java').read_bytes()==(experiment/'PolicyWriter.java').read_bytes()
    import threading
    ready=threading.Event()
    with concurrent.futures.ThreadPoolExecutor(3) as pool:
        list(pool.map(worker,[1,2,3]))

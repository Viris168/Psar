"""Isolated writer evaluation. Only the reviewed AI practice file can supply prompts."""
import csv, hashlib, json, shutil, subprocess, sys, tempfile
from contextlib import ExitStack
from pathlib import Path

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
DATA=ROOT.parent/'bilingual/ai-practice'
LAB=DATA.parent/'lab'
sys.path.insert(0,str(LAB))
from regression import DevCluster, config, live, check, require, save, time, uuid

def turn(ctx,key,q,lang,actor):
    work=ctx.work/'C'; trace=work/'trace.jsonl'; path=ctx.out/(key+'.json')
    require(not path.exists(),'duplicate')
    ledger=ctx.ledger()
    n=len(ledger)
    require(n+2<=117 and check(ledger)+2*live.MAX_CALL<=ctx.cap,'reserve')
    token=ctx.tokens[actor];port=ctx.ports['C']
    with live.post(port,live.BASE,{},token) as resp:
        cid=str(uuid.UUID(json.load(resp)['id']))
    row=dict(id=key,question=q,lang=lang,status='pending',first_ms=None,answer='',citations=[],conversation=cid)
    request=dict(clientMessageId=str(uuid.uuid4()),language=lang,text=q)
    offset=trace.stat().st_size if trace.exists() else 0
    save(path,row)
    permits=[work/'permit',work/'correction']
    for p in permits:
        with p.open('x') as fp:fp.write(key)
    start=time.monotonic()
    with live.post(port,live.BASE+'/'+cid+'/messages',request,token) as resp:
        live.consume(resp,row,start)
    paid=sum(not p.exists() for p in permits)
    for p in permits:p.unlink(missing_ok=True)
    for _ in range(40):
        ledger=ctx.ledger()
        if len(ledger)==n+max(1,paid) and ledger[-1]['settled']:break
        time.sleep(.1)
    with trace.open('rb') as f:
        f.seek(offset);row['trace']=[json.loads(x) for x in f]
    row['usage']=ledger[n:]
    require(not any(x in json.dumps(row,ensure_ascii=False,default=str).lower() for x in ctx.forbidden),'privacy')
    save(path,row)
    require(len(row['usage'])==max(1,paid) and all(x['conversation_id']==cid for x in ledger[n:]) and check(ledger)<=ctx.cap,'accounting')
    require(ctx.snapshot()==ctx.before,'business state')
    providers=[e['provider'] for e in row['trace'] if 'provider' in e]
    require(len(providers)==paid and paid in (1,2) and all(p==providers[0] for p in providers),'writer/retry parity')
    require(row['status']!='done' or (paid==2)==any('rejection' in e for e in row['trace']),'retry mismatch')
    print(key,row['status'],paid,check(ledger),flush=True)

def insert(work,name,marker,replacement):
    file=work/(name+'.java')
    text=file.read_text()
    require(text.count(marker)==1,marker)
    file.write_text(text.replace(marker,replacement))

def build(w):
    subprocess.run(['sh','scripts/m514/build.sh',w],check=True)
    shutil.copyfile(HERE/'PolicyWriter.java',w/'PolicyWriter.java')
    insert(w,'DeepSeekChatModel','String turnKey=java.nio.file.Files.readString(java.nio.file.Path.of("permit"));',"""
              var permit=java.nio.file.Path.of("permit");
              if(!java.nio.file.Files.exists(permit)) permit=java.nio.file.Path.of("correction");
              String turnKey=java.nio.file.Files.readString(permit);""")
    insert(w,'DeepSeekChatModel','Files.move(java.nio.file.Path.of("permit"),','Files.move(permit,')
    insert(w,'DeepSeekChatModel','"max_tokens", limit,','"response_format", Map.of("type","json_object"), "max_tokens", limit,')
    # Pass completed empty responses to the JSON validator. Keep stream integrity checks.
    insert(w,'DeepSeekChatModel','reader.selector = selector;', 'reader.selector = true;')
    insert(w,'HybridRetriever','    private Map<String,Object> parameters()', '''
    List<Passage> experimentPublicCorpus(Actor actor) {
        check(actor);
        var result=jdbc.query("select d.id,v.chunk_index,d.file_name,(v.metadata->>'page')::int,v.content "
            + ELIGIBLE + " order by d.file_name,v.chunk_index limit 18",parameters(),(rs,n)->new Passage(
            new Citation(rs.getObject(1,UUID.class),rs.getInt(2),rs.getString(3),rs.getInt(4)),rs.getString(5)));
        check(actor);
        return result;
    }
    private Map<String,Object> parameters()''')
    insert(w,'PolicyAnswers','    public record Discovery', '''
    public Answer experiment(Turn turn,ChatProvider provider,ChatProvider retry,int limit) {
        String text=turn.input().text();

        try {
            var request=java.nio.file.Files.readAllLines(java.nio.file.Path.of("question"));
            if(request.size()!=3 || !request.get(1).equals(turn.input().language()) ||
               !request.get(2).equals(text) || !"paired".equals(request.getFirst())
               || turn.actor().role()!=Actor.Role.CUSTOMER) throw NotFoundException.of("Request");

        } catch(java.io.IOException ex) {throw NotFoundException.of("Request");}
        String query=PRIVATE.matcher(text).replaceAll(" ").strip();
        return PolicyWriter.answer(turn,query,search,ai,provider,retry,limit);
    }
    public record Discovery''')
    # Test-only policy endpoint. No private order projection, shopping tools or fallback chat.
    file=w/'ChatStreamService.java'
    s=file.read_text()
    a=s.index('                String social = LocalReplies.answer')
    b=s.index('                if (reply.isEmpty()',a)
    file.write_text(s[:a]+'''                conversations.checkAccess(turn.actor());
                write("experiment",true);
                StoreTools.Request tool=null;
                var service=rag.getObject();
                var kind=OutputBudget.classify(turn.input().text());
                maxReplyTokens=costs.outputTokens(kind);
                var paid=meter.wrap(provider,kind);
                policy=service.experiment(turn,(messages,out)->{
                    checkRetry();
                    paid.stream(messages,out);
                },(messages,out)->{
                    checkRetry();
                    meter.finish(true);
                    var second=costs.turn(key);
                    boolean done=false;
                    try {
                        second.wrap(provider,kind).stream(messages,out);
                        done=true;
                    } finally {
                        second.finish(done);
                    }
                },maxReplyTokens);
                service.check(turn.actor(),policy.citations());
                delta(policy.text());
'''+s[b:])
    cp=str(w/'classes')+':'+(w/'cp').read_text()
    subprocess.run(['javac','-proc:full','-cp',cp,'-d',w/'classes',*[w/(k+'.java') for k in
                    ['HybridRetriever','PolicyWriter','PolicyAnswers','ChatStreamService','DeepSeekChatModel']],HERE/'Replay.java'],check=True)
    subprocess.run(['java','-cp',cp,'com.psar.ai.service.rag.Replay',DATA/'writer-reproduction/all'],check=True)
    subprocess.run(['sh',HERE/'check.sh',w],check=True)

def main():
    source=DATA/'AI-practice-102-with-answers.csv'
    require(hashlib.sha256(source.read_bytes()).hexdigest()=='b55a96da4618e432bb3aed6f65f638acafcb0d787d838a6a191eac2565b64dcd','practice set changed')
    with source.open(encoding='utf-8-sig') as f:
        prompts=[(r['id'],r['language'],r['question']) for r in csv.DictReader(f)]
    require(len(prompts)==102 and len(set(q for _,_,q in prompts))==102,'input')
    plan=[('paired',i,l,q) for i,l,q in prompts]
    out=DATA/'json-single'
    out.mkdir(exist_ok=True)
    cfg=config()
    live.preflight()
    live.check_images(cfg)
    with tempfile.TemporaryDirectory(prefix='writer-') as root:
        base=Path(root)/'build'
        base.mkdir()
        build(base)
        index=0
        while index<len(plan):
            with ExitStack() as stack:
                w=Path(stack.enter_context(tempfile.TemporaryDirectory(dir=root)))
                shutil.copytree(base/'classes',w/'classes')
                (w/'cp').write_text((base/'cp').read_text())
                ctx=DevCluster(stack,w,cfg)
                ctx.start()
                settings=json.loads((w/'C/checked.json').read_bytes())
                baseline=json.loads((LAB/'regression20/settings.json').read_bytes())
                require(all(settings[k]==v for k,v in baseline.items() if k!='memory.redis-port'),'settings')
                (out/f'settings{index}.json').write_text(json.dumps(settings,indent=2))
                while index<len(plan):
                    arm,i,l,q=plan[index]
                    ctx.out=out/arm
                    ctx.out.mkdir(exist_ok=True)
                    key=i+'-'+l
                    path=ctx.out/(key+'.json')
                    if path.exists():
                        r=json.loads(path.read_bytes())
                        require(r['question']==q and r['status']!='pending' and len(r['usage']) in (1,2) and
                                all(u['settled'] for u in r['usage']),'incomplete turn, inspect without replay')
                        index+=1
                        continue
                    rows=ctx.ledger()
                    if check(rows)+2*live.MAX_CALL>ctx.cap or len(rows)+2>117:break
                    (w/'C/question').write_text(chr(10).join((arm,l,q)))
                    print(arm,end=' ',flush=True)
                    turn(ctx,key,q,l,1+(int(i)-1)%5)

                    index+=1
if __name__=='__main__':main()

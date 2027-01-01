"""Isolated writer evaluation. Only the reviewed AI practice file can supply prompts."""
import csv, hashlib, json, shutil, subprocess, sys, tempfile
from contextlib import ExitStack
from pathlib import Path

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
DATA=ROOT.parent/'bilingual/ai-practice'
LAB=DATA.parent/'lab'
sys.path.insert(0,str(LAB))
from regression import DevCluster, config, live, check, turn, require

def insert(work,name,marker,replacement):
    file=work/(name+'.java')
    text=file.read_text()
    require(text.count(marker)==1,marker)
    file.write_text(text.replace(marker,replacement))

def build(w):
    subprocess.run(['sh','scripts/m514/build.sh',w],check=True)
    shutil.copyfile(HERE/'PolicyWriter.java',w/'PolicyWriter.java')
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
    public Answer experiment(Turn turn,ChatProvider provider,int limit) {
        String text=turn.input().text();
        String arm;
        try {
            var request=java.nio.file.Files.readAllLines(java.nio.file.Path.of("question"));
            if(request.size()!=3 || !request.get(1).equals(turn.input().language()) ||
               !request.get(2).equals(text) || !java.util.Set.of("all","current").contains(request.getFirst())
               || turn.actor().role()!=Actor.Role.CUSTOMER) throw NotFoundException.of("Request");
            arm=request.getFirst();
        } catch(java.io.IOException ex) {throw NotFoundException.of("Request");}
        String query=PRIVATE.matcher(text).replaceAll(" ").strip();
        return PolicyWriter.answer(turn,query,search,ai,provider,limit,arm.equals("all"));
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
                },maxReplyTokens);
                service.check(turn.actor(),policy.citations());
                delta(policy.text());
'''+s[b:])
    cp=str(w/'classes')+':'+(w/'cp').read_text()
    subprocess.run(['javac','-proc:full','-cp',cp,'-d',w/'classes',*[w/(k+'.java') for k in
                    ['HybridRetriever','PolicyWriter','PolicyAnswers','ChatStreamService']]],check=True)

def main():
    source=DATA/'AI-practice-102-with-answers.csv'
    require(hashlib.sha256(source.read_bytes()).hexdigest()=='b55a96da4618e432bb3aed6f65f638acafcb0d787d838a6a191eac2565b64dcd','practice set changed')
    with source.open(encoding='utf-8-sig') as f:
        prompts=[(r['id'],r['language'],r['question']) for r in csv.DictReader(f)]
    require(len(prompts)==102 and len(set(q for _,_,q in prompts))==102,'input')
    plan=[(arm,i,l,q) for i,l,q in prompts for arm in
          (('current','all') if int(i)%4 in (1,2) else ('all','current'))]
    out=DATA/'writer'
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
                        require(r['question']==q and r['status']!='pending' and len(r['usage'])==1 and
                                r['usage'][0]['settled'],'incomplete turn, inspect without replay')
                        index+=1
                        continue
                    rows=ctx.ledger()
                    if check(rows)+2*live.MAX_CALL>ctx.cap or len(rows)+2>117:break
                    (w/'C/question').write_text(chr(10).join((arm,l,q)))
                    print(arm,end=' ',flush=True)
                    turn(ctx,key,q,l,1+(int(i)-1)%5)
                    require(len(json.loads(path.read_bytes())['usage'])==1,'unexpected retry')
                    index+=1
if __name__=='__main__':main()

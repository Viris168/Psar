"""Compile test instrumentation in a private directory, never modify production sources."""
from pathlib import Path
import shutil, subprocess, sys, xml.etree.ElementTree as ET
if not __debug__:
    raise RuntimeError("Instrumentation checks require assertions")
out=Path(sys.argv[1]).resolve()
src=out/'src/main/java/com/psar/ai'
report=next(Path('backend/target/surefire-reports').glob('TEST-com.psar.ai.ChatControllerTest.xml'))
jars=ET.parse(report).find('./properties/property[@name="java.class.path"]').get("value")
cp=str(out/'target/classes')+':'+':'.join(x for x in jars.split(':') if x.endswith('.jar'))
(out/'cp').write_text(cp)
for name in ('Seed.java','Main.java'):
    shutil.copyfile(Path(__file__).with_name('overlay')/name,out/name)
def instrument(name, changes):
    p=src/(name+'.java')
    s=p.read_text().replace('package '+('com.psar.ai.'+name.rpartition('/')[0].replace('/','.'))+';', 'package '+('com.psar.ai.'+name.rpartition('/')[0].replace('/','.'))+';\nimport static com.psar.acceptance.Trace.write;')
    for needle,replace in changes:
        assert s.count(needle)==1,needle
        s=s.replace(needle,replace)
    (out/p.name).write_text(s)
(out/'Trace.java').write_text('''package com.psar.acceptance;
import java.nio.file.*;
public final class Trace {
 static final com.fasterxml.jackson.databind.ObjectMapper mapper=new com.fasterxml.jackson.databind.ObjectMapper();
 public static synchronized void write(String key,Object obj){
  try{ Files.writeString(Path.of(System.getenv("PSAR_TRACE")),mapper.writeValueAsString(java.util.Map.of(key,obj))+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND); }
  catch(java.io.IOException ex){ throw new IllegalStateException(ex); }
 }
}''')
instrument('service/chat/ChatStreamService',[('if (local != null) {','''write("route",local!=null?"social":order!=null?"mixed":query!=null?"policy":tool!=null?"tool":"chat");
                if (local != null) {'''),('var owned=tools.ownedOrder(turn.actor(),id);','write("tool","ownedOrder");var owned=tools.ownedOrder(turn.actor(),id);write("owned",owned.publicProduct().orElse("NONE"));'),('delta(tools.answer','write("tool",tool.getClass().getSimpleName());delta(tools.answer'),('var messages = memory.prompt(turn);','var messages = memory.prompt(turn); write("messageCount",messages.size()); write("userHashes",messages.stream().filter(m->m instanceof org.springframework.ai.chat.messages.UserMessage).map(m->Integer.toHexString(m.getText().hashCode())).toList());')])
instrument('service/rag/HybridRetriever',[('search(Actor actor,String query) {','''search(Actor actor,String query) {
        write("search",query); var start=System.nanoTime();
        var before=cacheCounters.snapshot();
        try {
            var result=observedSearch(actor,query);
            write("complete",pages(result));
            return result;
        } finally {
            var after=cacheCounters.snapshot();
            write("retrieval",Map.of("ms",(System.nanoTime()-start)/1e6,
              "rh",after.referenceHits()-before.referenceHits(),"rm",after.referenceMisses()-before.referenceMisses(),
              "vh",after.vectorHits()-before.vectorHits(),"vm",after.vectorMisses()-before.vectorMisses()));
        }
    }
    private static List<String> pages(List<Passage> values) {
        return values.stream().map(p->p.source().title()+"#"+p.source().page()).toList();
    }
    private List<Passage> observedSearch(Actor actor,String query) {'''),
('var ranked=rank(hits','''write("candidates",hits.stream().map(h->List.of(pages(List.of(h.passage())).getFirst(),h.lexical(),h.similarity())).toList());
        long rankStart=System.nanoTime(); var ranked=rank(hits'''),
('if (ranked.isEmpty() &&','''write("rankNs",System.nanoTime()-rankStart);write("ranked",pages(ranked));
        if (ranked.isEmpty() &&'''),
('var ranked = rerank ?', 'write("exact",pages(exact)); write("rrf",pages(top)); var ranked = rerank ?'),
('if (exact.isEmpty()) return ranked;', 'write("reranked",pages(ranked)); if (exact.isEmpty()) return ranked;'),
('var cached=cache.lookup(key,this::passage);','long rt=System.nanoTime();var cached=cache.lookup(key,this::passage);write("referenceNs",System.nanoTime()-rt);'),
('else args.put("vector",embed(actor,query));','else {long et=System.nanoTime();args.put("vector",embed(actor,query));write("embedNs",System.nanoTime()-et);}'),
('var hits=fetch(sql,args);','long st=System.nanoTime();var hits=fetch(sql,args);write("sqlNs",System.nanoTime()-st);')])
instrument('service/rag/PolicyAnswers',[('if (candidates.isEmpty())','long sel=System.nanoTime();if (candidates.isEmpty())'),('String text=PolicyEvidence.heading','write("selectionNs",System.nanoTime()-sel); write("selected",selected.stream().map(p->p.source().title()+"#"+p.source().page()).toList()); String text=PolicyEvidence.heading')])
instrument('config/DeepSeekChatModel',[('var reader = new Frames();','''try{
              if (!"deepseek-v4-pro".equals(request.get("model")) || limit>1024 || messages.toString().contains("faf68f6f") || messages.toString().contains("CORAL-573") || messages.toString().contains("@acceptance.invalid")) throw invalid();
              String turnKey=java.nio.file.Files.readString(java.nio.file.Path.of("permit"));
              if (turnKey.startsWith("D329-") && limit != switch(turnKey){
                  case "D329-04" -> 200;
                  case "D329-05" -> 500;
                  case "D329-06" -> 1024;
                  default -> -1;
              }) throw invalid();
              java.nio.file.Files.move(java.nio.file.Path.of("permit"),java.nio.file.Path.of("used"),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }catch(java.io.IOException ex){throw invalid();}
            var reader = new Frames();long t0=System.nanoTime();
            write("provider",Map.of("model",request.get("model"),"cap",limit));'''),
('.timeout(settings.timeout());','.doFinally(x->write("providerNs",System.nanoTime()-t0)).timeout(settings.timeout());'),
('if (!"stop".equals','write("finish",choice.path("finish_reason").asText()); if (!"stop".equals'),
('metadata.usage(new DefaultUsage','''write("usage", Map.of("input",input,"output",output,"total",total,
                "cached",hit==null?"unknown":hit.tokens(),"uncached",misses==null?"unknown":misses));
                metadata.usage(new DefaultUsage''')])
subprocess.run(['javac','-proc:full','-cp',cp,'-d',out/'classes',*[out/n for n in ('Main.java','Seed.java','PolicyAnswers.java','Trace.java','HybridRetriever.java','ChatStreamService.java','DeepSeekChatModel.java')]],check=True)

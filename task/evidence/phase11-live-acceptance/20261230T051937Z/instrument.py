"""Compile observational overlays only. Run from repo with python3 path/to/instrument.py."""
from pathlib import Path
import subprocess, xml.etree.ElementTree as ET
out=Path('/tmp/psar-20261230T051937Z')
out.mkdir(mode=0o700, exist_ok=True)
src=Path('backend/src/main/java/com/psar/ai')
cp=ET.parse('backend/target/surefire-reports/TEST-com.psar.ai.service.memory.PromptPrefixTest.xml').find('./properties/property[@name="java.class.path"]').get("value")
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
                if (local != null) {'''),('var messages = memory.prompt(turn);','var messages = memory.prompt(turn); write("messageCount",messages.size());')])
instrument('service/rag/HybridRetriever',[('search(Actor actor,String query) {','''search(Actor actor,String query) {
        var start=System.nanoTime();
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
    private List<String> pages(List<Passage> values) {
        return values.stream().limit(5).map(p->p.source().title()+"#"+p.source().page()).toList();
    }
    private List<Passage> observedSearch(Actor actor,String query) {'''),
('if (ranked.isEmpty() &&','''write("keyword",pages(hits.stream().filter(Hit::lexical).map(Hit::passage).toList()));
        write("vector",pages(hits.stream().filter(h->!h.lexical()).map(Hit::passage).toList()));
        write("rrf",pages(fuse(hits,terms,PolicyText.khmer(query)?minKm:minEn,false)));
        write("reranked",pages(fuse(hits,terms,PolicyText.khmer(query)?minKm:minEn,rerank)));
        write("ranked",pages(ranked));
        if (ranked.isEmpty() &&''')])
instrument('config/DeepSeekChatModel',[('var reader = new Frames();','''var reader = new Frames();
            write("provider",Map.of("model",request.get("model"),"cap",limit));'''),
('if (!"stop".equals','write("finish",choice.path("finish_reason").asText()); if (!"stop".equals'),
('metadata.usage(new DefaultUsage','''write("usage", Map.of("input",input,"output",output,"total",total,
                "cached",hit==null?"unknown":hit.tokens(),"uncached",misses==null?"unknown":misses));
                metadata.usage(new DefaultUsage''')])
subprocess.run(['javac','-proc:full','-cp',cp,'-d',out/'classes',*[out/n for n in ('Trace.java','HybridRetriever.java','ChatStreamService.java','DeepSeekChatModel.java')]],check=True)

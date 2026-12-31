import org.springframework.boot.SpringApplication;
public class Main {
 public static void main(String[] args)throws Exception{
 var ctx=SpringApplication.run(com.psar.PsarApplication.class,args);
 var e=ctx.getEnvironment();
 var lines=new java.util.ArrayList<String>();
 for(String k:"enabled provider chat-model embedding-model timeout max-output-tokens max-context-tokens memory-turns requests-per-minute rag.enabled rag.rerank rag.cache rag.parallel rag.warmup rag.rewrite rag.min-en rag.min-km rag.lexical-fallback memory.redis-enabled memory.redis-port cost.enabled cost.paid-enabled cost.local-replies-enabled cost.adaptive-output-enabled cost.policy-selector-tokens cost.daily-usd cost.user-daily-usd cost.conversation-usd cost.default-price cost.routing-enabled".split(" "))lines.add(k+"="+e.getProperty("app.ai."+k));
 java.nio.file.Files.write(java.nio.file.Path.of("effective"),lines);
 }
}

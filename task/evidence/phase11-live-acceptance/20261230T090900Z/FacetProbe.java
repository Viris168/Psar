import java.nio.file.*;
import java.util.regex.Pattern;
class FacetProbe {
 public static void main(String[] args)throws Exception{
 var type=Class.forName("com.psar.ai.service.rag.PolicyEvidence");
 var question=new com.fasterxml.jackson.databind.ObjectMapper().readTree(Path.of("turns/EN09.json").toFile()).get("question").asText();
 String page=Files.readAllLines(Path.of("index.txt")).stream().filter(s->s.startsWith("palm.pdf|")&&s.contains("|PUBLIC|1|2|")).findFirst().orElseThrow().split("[|]")[6];
 for(var name:new String[]{"FULL_RULE","RULE","CONDITION","REQUIREMENT","EXCLUSION"}){
 var field=type.getDeclaredField(name);field.setAccessible(true);
 System.out.println(name+" "+((Pattern)field.get(null)).matcher(name.equals("FULL_RULE")?question:page).find());
 }
 var method=type.getDeclaredMethod("requestedFacets",String.class,String.class);method.setAccessible(true);
 System.out.println("requestedFacets "+method.invoke(null,question,page));
 }
}

import java.nio.file.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.chat.TurnBudget;
class Count {public static void main(String[] args)throws Exception{
for(String file:args){
var row=new ObjectMapper().readTree(Files.readString(Path.of(file)));
System.out.println(row.get("id").asText()+" "+TurnBudget.tokens(row.get("answer").asText()));}}}

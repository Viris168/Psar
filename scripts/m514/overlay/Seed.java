package com.psar.ai.service.rag;
import com.fasterxml.jackson.databind.*;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.tool.Actor;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.file.*;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;

public class Seed {
  public static void main(String[] args) throws Exception {
    Path dir=Path.of("./rag/policies");
    Files.createDirectories(dir);
    ObjectMapper m=new ObjectMapper();
    var data=m.readTree(Path.of("seed.json").toFile());
    var ai=new AiProperties(true,AiProperties.Provider.DEEPSEEK,null,null,null,"embeddinggemma:300m",URI.create("http://127.0.0.1:"+System.getenv("EMBED_PORT")+""),Duration.ofSeconds(15),1024,4096,10,2,2,6,8192,4,2);
    var source=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:"+System.getenv("PG_PORT")+"/acceptance","postgres",Files.readString(Path.of("./pg")).strip());
    var db=new JdbcTemplate(source);
    var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
    var docs=new PolicyDocuments(db,tx,null,id->new Actor(id,Actor.Role.valueOf(db.queryForObject("select role from users where id=? and is_active",String.class,id))),ai,null);
    var f=PolicyDocuments.class.getDeclaredField("directory");
    f.setAccessible(true); f.set(docs,dir);
    var worker=new PolicyWorker(docs,m,db,new PolicyEmbeddings(ai,m),ai,tx);
    if(db.queryForObject("select count(*) from documents",Integer.class)!=0) throw new IllegalStateException("Expected empty database");
    long owner=db.queryForObject("select id from users where email='customer1@acceptance.invalid' and role='CUSTOMER'",Long.class);
    tx.executeWithoutResult(t->{
      long admin=db.queryForObject("insert into users(email,password_hash,role) values ('indexer@acceptance.invalid','!','ADMIN') returning id",Long.class);
      for(var p:data.get("products")){
        var c=p.get("category").asText();
        db.update("insert into categories(name,slug) values (?,lower(?)) on conflict(slug) do nothing",c,c);
        db.update("insert into products(sku,name,name_kh,slug,category_id,cost_price,sell_price,quantity) select ?,?,?,lower(?),id,1,?,20 from categories where name=?",p.get("sku").asText(),p.get("name").asText(),p.get("nameKh").asText(),p.get("sku").asText(),p.get("usd").asInt(),c);
      }
      db.update("insert into stock_movements(product_id,type,quantity,balance_after,reason,created_by) select id,'IN',20,20,'CORRECTION',? from products",admin);
      var o=data.get("order");
      long order=db.queryForObject("insert into orders(public_id,user_id,status,payment_method,delivery_type,receiver_name,receiver_phone,province,shipping_address,subtotal,delivery_fee,total_amount,created_at) select ?::uuid,?,'DELIVERED','CASH_ON_DELIVERY','CITY','Test','000000000','Phnom Penh','Test',sell_price,0,sell_price,'2026-12-20' from products where sku=? returning id",Long.class,o.get("publicId").asText(),owner,o.get("sku").asText());
      db.update("insert into order_items(order_id,product_id,product_name,sku,quantity,unit_price,line_total) select ?,id,name,sku,1,sell_price,sell_price from products where sku=?",order,o.get("sku").asText());
      db.update("insert into order_status_history(order_id,status,created_at) values (?,'DELIVERED',?::timestamptz)",order,o.get("deliveredAt").asText());
      db.update("insert into payments(order_id,method,amount,status,paid_at) select id,payment_method,total_amount,'SUCCESS',?::timestamptz from orders where id=?",o.get("deliveredAt").asText(),order);
      for(var document:data.get("documents")){
        var id=UUID.randomUUID(); var file=dir.resolve(id+".pdf");
        try(var pdf=new PDDocument()){
          var font=new PDType1Font(Standard14Fonts.FontName.HELVETICA);
          for(var page:document.get("pages")){
            var sheet=new PDPage();pdf.addPage(sheet);
            try(var text=new PDPageContentStream(pdf,sheet)){
              text.beginText();text.setFont(font,8);text.newLineAtOffset(15,735);
              String line=page.asText();if(font.getStringWidth(line)*.008>580)throw new IllegalArgumentException();
              text.showText(line);text.endText();
            }
          }
          pdf.save(file.toFile());
          byte[] bytes=Files.readAllBytes(file);
          var chunks=PolicyText.parse(bytes);
          if(chunks.size()!=document.get("pages").size())throw new IllegalStateException();
          for(var chunk:chunks)if(!chunk.input().equals(document.get("pages").get(chunk.page()-1).asText()))throw new IllegalStateException();
          long index=db.queryForObject("insert into documents(id,file_name,storage_key,uploaded_by,audience,embedding_model,pipeline,file_hash) values(?,?,?,?,'PUBLIC',?,?,?) returning indexing_id",Long.class,id,document.get("file").asText(),id+".pdf",admin,ai.embeddingModel(),PolicyText.PIPELINE,PolicyText.hash(bytes));
          worker.process(index);
          db.update("update documents set audience=? where id=?",document.get("audience").asText(),id);
          System.out.println(document.get("file").asText()+" "+id+" "+chunks.size());
        }catch(Exception e){throw new RuntimeException(e);}
      }
      db.update("update users set is_active=false where id=?",admin);
    });
    System.out.println(db.queryForList("select audience,count(*) chunks,min(vector_dims(embedding)) dims from documents join vector_store on document_id=documents.id where status='READY' and is_current group by audience"));
  }
}

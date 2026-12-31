package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.TurnBudget;
import com.psar.common.exception.BadRequestException;
import com.psar.common.exception.ForbiddenException;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name={"app.ai.enabled","app.ai.rag.enabled","app.messaging.enabled"},havingValue="true")
public class PolicyWorker {
    private final PolicyDocuments documents;
    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;
    private final Retriever.Embeddings embeddings;
    private final AiProperties ai;
    private final TransactionTemplate tx;

    record Job(UUID id,UUID key,int version,long owner,String title,String hash,UUID attempt) {}
    record Row(String content,String metadata,String codes,String vector) {}

    @RabbitListener(queues="q.ai.document")
    public void receive(Message message) throws IOException {
        var e=mapper.readValue(message.getBody(),EventEnvelope.class);
        if (!Route.DOCUMENT_UPLOADED.key().equals(e.routingKey())
                || !e.routingKey().equals(message.getMessageProperties().getReceivedRoutingKey()))
            throw new AmqpRejectAndDontRequeueException("Invalid document event");
        process(e.aggregateId());
    }

    // A duplicate delivery may have acknowledged a crashed writer's message.
    @Scheduled(fixedDelay=60000)
    public void recover() {
        tx.executeWithoutResult(status -> jdbc.queryForList("""
                update documents set attempt_id=null, lease_until=null, failures=failures+1,
                     status=case when failures>=3 then 'FAILED' else 'PROCESSING' end,
                     error_code='LEASE_EXPIRED'
                where lease_until<now() and status='PROCESSING' and not withdrawn
                returning indexing_id
                """,Long.class).forEach(documents::enqueue));
    }

    public void process(long index) {
        var result=jdbc.query("""
                update documents set attempt_id=gen_random_uuid(),lease_until=now()+interval '2 minutes'
                where indexing_id=? and attempt_id is null and not withdrawn and status='PROCESSING'
                  and audience='PUBLIC' and pipeline=? and embedding_model=?
                returning id,document_key,version,uploaded_by,file_name,file_hash,attempt_id
                """,(r,n)->new Job(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getInt(3),
                r.getLong(4),r.getString(5),r.getString(6),r.getObject(7,UUID.class)),index,PolicyText.PIPELINE,ai.embeddingModel());
        if (result.isEmpty()) {
            // Never silently acknowledge an unprocessable job after a model change.
            jdbc.update("""
                    update documents set status='FAILED',error_code='MODEL_CHANGED'
                    where indexing_id=? and status='PROCESSING' and attempt_id is null and not withdrawn
                      and (pipeline is distinct from ? or embedding_model<>?)
                    """,index,PolicyText.PIPELINE,ai.embeddingModel());
            return;
        }
        Job job=result.getFirst();
        try {
            documents.admin(job.owner());
            byte[] pdf=documents.load(job.id());
            if (!PolicyText.hash(pdf).equals(job.hash())) throw new BadRequestException("Content changed");
            var chunks=PolicyText.parse(pdf);
            var rows=new ArrayList<Row>();
            for (var chunk : chunks) {
                if (jdbc.update("""
                        update documents set lease_until=now()+interval '2 minutes'
                        where id=? and attempt_id=? and lease_until>now() and not withdrawn
                        """,job.id(),job.attempt())!=1) return;
                rows.add(prepare(job,chunk,rows.size()));
            }
            tx.executeWithoutResult(status -> publish(job,rows));
        } catch (Exception failure) {
            boolean permanent=failure instanceof BadRequestException || failure instanceof ForbiddenException;
            jdbc.update("""
                    update documents set attempt_id=null,lease_until=null,failures=failures+1,error_code=?,
                    status=case when failures>=3 or ? then 'FAILED' else 'PROCESSING' end
                    where id=? and attempt_id=?
                    """,permanent?"INVALID_DOCUMENT":"INDEX_FAILED",permanent,job.id(),job.attempt());
            if (permanent) throw new AmqpRejectAndDontRequeueException("Invalid policy");
            throw new IllegalStateException("Document indexing failed");
        }
    }

    private Row prepare(Job job, PolicyText.Chunk chunk, int index) throws IOException {
        var words=PolicyText.terms(job.title()+" "+chunk.input());
        var meta=new LinkedHashMap<String,Object>();
        meta.put("documentId",job.id());
        meta.put("chunkIndex",index);
        meta.put("page",chunk.page());
        meta.put("title",job.title());
        meta.put("heading",chunk.heading());
        meta.put("language",PolicyText.khmer(chunk.input())?"km":"en");
        meta.put("tokenCount",TurnBudget.tokens(chunk.input()));
        meta.put("contentHash",PolicyText.hash(chunk.input().getBytes(StandardCharsets.UTF_8)));
        meta.put("pipeline",PolicyText.PIPELINE);
        meta.put("searchText",String.join(" ",words));
        return new Row(chunk.input(),mapper.writeValueAsString(meta),String.join(",",PolicyText.codes(words)),
                PolicyEmbeddings.vector(embeddings.embed(chunk.input())));
    }

    // All external work is finished. Serialize competing publications in a consistent order.
    private void publish(Job job,List<Row> rows) {
        jdbc.queryForList("select id from documents where document_key=? order by version for update",UUID.class,job.key());
        documents.admin(job.owner());
        if (jdbc.update("""
                update documents set expected_chunks=? where id=? and attempt_id=? and not withdrawn and lease_until>now()
                """,rows.size(),job.id(),job.attempt())!=1) return;
        if (jdbc.update("""
                update documents set status='FAILED',error_code='SUPERSEDED',attempt_id=null,lease_until=null
                where id=? and exists(select 1 from documents where document_key=? and version>? and is_current)
                """,job.id(),job.key(),job.version())==1) return;
        jdbc.batchUpdate("""
                insert into vector_store(content,metadata,identifiers,embedding)
                values(?,cast(? as jsonb),string_to_array(?,','),cast(? as vector))
                on conflict(document_id,chunk_index) do update set content=excluded.content,metadata=excluded.metadata,
                 identifiers=excluded.identifiers,embedding=excluded.embedding
                """,rows,50,(ps,row)->{
            ps.setString(1,row.content());
            ps.setString(2,row.metadata());
            ps.setString(3,row.codes());
            ps.setString(4,row.vector());
        });
        jdbc.update("update documents set is_current=false where document_key=? and is_current",job.key());
        if (jdbc.update("""
                update documents d set status='READY',is_current=true,attempt_id=null,lease_until=null,error_code=null
                where id=? and attempt_id=? and (select count(*)=d.expected_chunks and min(chunk_index)=0
                  and max(chunk_index)=d.expected_chunks-1 and bool_and((metadata->>'page')::int>0 and terms is not null)
                  from vector_store where document_id=d.id)
                """,job.id(),job.attempt())!=1) throw new IllegalStateException("Incomplete index");
    }
}

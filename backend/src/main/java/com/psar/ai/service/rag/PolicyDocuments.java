package com.psar.ai.service.rag;

import com.psar.ai.config.AiProperties;
import com.psar.audit.service.AuditService;
import java.util.Map;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.*;
import com.psar.common.web.PageResponse;
import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.OutboxPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name="app.ai.rag.enabled",havingValue="true")
public class PolicyDocuments {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final OutboxPublisher outbox;
    private final Actor.Resolver actors;
    private final AiProperties ai;
    private final AuditService audit;
    @Value("${app.ai.rag.directory}") private Path directory;

    public record Document(UUID id,String fileName,int version,String audience,String status,String errorCode,boolean current) {}

    void admin(long user) {
        if (!ai.enabled() || actors.requireActive(user).role()!=Actor.Role.ADMIN)
            throw new ForbiddenException("Document management unavailable");
    }

    public PageResponse<Document> list(long user, Pageable requested) {
        admin(user);
        var page=PageRequest.of(requested.getPageNumber(),Math.min(100,requested.getPageSize()));
        var rows=jdbc.query("""
                select id,file_name,version,audience,status,error_code,is_current from documents
                where not withdrawn order by indexing_id desc limit ? offset ?
                """,(r,n)->new Document(r.getObject(1,UUID.class),r.getString(2),r.getInt(3),
                r.getString(4),r.getString(5),r.getString(6),r.getBoolean(7)),page.getPageSize(),page.getOffset());
        return PageResponse.from(new PageImpl<>(rows,page,jdbc.queryForObject(
                "select count(*) from documents where not withdrawn",Long.class)));
    }

    public Document upload(long user, MultipartFile file,String audience,UUID base) throws IOException {
        admin(user);
        String name=file.getOriginalFilename();
        if (name==null || !name.matches("(?iu)[^/\\\\\\p{Cntrl}]{1,180}\\.pdf") ||
                !"application/pdf".equalsIgnoreCase(file.getContentType()) || file.getSize()>10*1024*1024)
            throw new BadRequestException("One PDF required");
        if (!"PUBLIC".equals(audience)) throw new BadRequestException("Only PUBLIC is supported");
        byte[] bytes=file.getBytes();
        PolicyText.parse(bytes);
        UUID id=UUID.randomUUID();
        Files.createDirectories(directory,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        var path=directory.resolve(id+".pdf");
        Files.createFile(path,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            Files.write(path,bytes);
            return tx.execute(status -> {
                admin(user);
                UUID key=base==null ? UUID.randomUUID() : lock(base,true);
                int version=jdbc.queryForObject("select coalesce(max(version),0)+1 from documents where document_key=?",
                        Integer.class,key);
                long job=jdbc.queryForObject("""
                        insert into documents(id,document_key,version,file_name,storage_key,uploaded_by,audience,
                          embedding_model,pipeline,file_hash) values(?,?,?,?,?,?,'PUBLIC',?,?,?) returning indexing_id
                        """,Long.class,id,key,version,name,id+".pdf",user,ai.embeddingModel(),PolicyText.PIPELINE,PolicyText.hash(bytes));
                enqueue(job);
                audit.recordCreate("POLICY_DOCUMENT",id.toString(),Map.of(
                        "operation",base==null?"UPLOAD":"REPLACE","version",version,"audience","PUBLIC"));
                return new Document(id,name,version,"PUBLIC","PROCESSING",null,false);
            });
        } catch (RuntimeException | IOException e) {
            Files.deleteIfExists(path);
            throw e;
        }
    }

    private UUID lock(UUID id, boolean current) {
        return jdbc.queryForList("select document_key from documents where id=? and audience='PUBLIC' and not withdrawn"
                +(current?" and is_current":"")+" for update",UUID.class,id)
                .stream().findFirst().orElseThrow(()->new ConflictException("Document version unavailable"));
    }

    void enqueue(long job) {
        outbox.publish(new DomainEvent(Route.DOCUMENT_UPLOADED,new DomainEvent.DocumentVersion(job)));
    }

    public void withdraw(long user,UUID id) {
        admin(user);
        tx.executeWithoutResult(status -> {
            if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from documents where id=? and withdrawn)",Boolean.class,id))) return;
            UUID key=lock(id,true);
            jdbc.update("""
                    update documents set withdrawn=true,is_current=false,attempt_id=null,lease_until=null
                    where document_key=?
                    """,key);
            audit.recordDelete("POLICY_DOCUMENT",id.toString(),Map.of("operation","WITHDRAW"));
        });
    }

    public void retry(long user,UUID id) {
        admin(user);
        tx.executeWithoutResult(status -> {
            lock(id,false);
            var jobs=jdbc.queryForList("""
                    update documents set status='PROCESSING',failures=0,error_code=null
                    where id=? and status='FAILED' and embedding_model=? and pipeline=? returning indexing_id
                    """,Long.class,id,ai.embeddingModel(),PolicyText.PIPELINE);
            if (jobs.isEmpty()) throw new ConflictException("Version cannot be retried");
            enqueue(jobs.getFirst());
            audit.recordDocumentRetry(user,id);
        });
    }

    byte[] load(UUID id) throws IOException {
        return Files.readAllBytes(directory.resolve(id+".pdf"));
    }
}

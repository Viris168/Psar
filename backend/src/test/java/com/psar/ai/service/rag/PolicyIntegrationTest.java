package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.tool.Actor;
import com.psar.messaging.outbox.OutboxPublisher;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PolicyIntegrationTest {
    @Test void publishReplayFailReplaceAndWithdraw(@TempDir Path folder) throws Exception {
        try (var postgres=new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            postgres.start();
            var db=new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
            Flyway.configure().dataSource(db).load().migrate();
            var jdbc=new JdbcTemplate(db);
            var tx=new TransactionTemplate(new DataSourceTransactionManager(db));
            var mapper=new ObjectMapper();
            long user=jdbc.queryForObject("insert into users(email,password_hash,role) values ('rag@psar.test','fixture','ADMIN') returning id",Long.class);
            var admin=new Actor(user,Actor.Role.ADMIN);
            var ai=mock(AiProperties.class);
            when(ai.enabled()).thenReturn(true);
            when(ai.embeddingModel()).thenReturn("fixture");
            var docs=new PolicyDocuments(jdbc,tx,new OutboxPublisher(jdbc,mapper,Clock.systemUTC()),i->admin,ai,mock(com.psar.audit.service.AuditService.class));
            ReflectionTestUtils.setField(docs,"directory",folder);
            float[] vector=new float[768];
            vector[0]=1;
            var worker=new PolicyWorker(docs,mapper,jdbc,s->vector,ai,tx);
            var search=new HybridRetriever(new NamedParameterJdbcTemplate(jdbc),i->admin,s->vector,ai);
            var v1=docs.upload(user,upload("Seven days"),"PUBLIC",null);
            long one=job(jdbc,v1.id());
            assertThat(search.search(admin,"return policy")).isEmpty();
            worker.process(one);
            worker.process(one);
            assertThat(search.search(admin,"return policy")).singleElement()
                    .satisfies(p->assertThat(p.text()).contains("Seven days"));
            var v2=docs.upload(user,upload("Fourteen days"),"PUBLIC",v1.id());
            long two=job(jdbc,v2.id());
            vector[0]=0;
            assertThatThrownBy(()->worker.process(two)).isInstanceOf(IllegalStateException.class);
            vector[0]=1;
            assertThat(search.search(admin,"return policy").getFirst().source().documentId()).isEqualTo(v1.id());
            worker.process(two);
            assertThat(search.search(admin,"return policy").getFirst().text()).contains("Fourteen days");
            assertThat(jdbc.queryForObject("select count(*) from vector_store",Long.class)).isEqualTo(2);
            // Queue two replacements, publish the latest first, then recover the stale worker.
            var old=docs.upload(user,upload("Obsolete"),"PUBLIC",v2.id());
            var latest=docs.upload(user,upload("Twenty days"),"PUBLIC",v2.id());
            var stale=job(jdbc,old.id());
            jdbc.update("update documents set attempt_id=gen_random_uuid(),lease_until=now()-interval '1 minute' where id=?",old.id());
            worker.process(job(jdbc,latest.id()));
            worker.recover();
            worker.process(stale);
            assertThat(jdbc.queryForObject("select error_code from documents where id=?",String.class,old.id())).isEqualTo("SUPERSEDED");
            assertThat(search.search(admin,"return policy").getFirst().text()).contains("Twenty days");
            when(ai.embeddingModel()).thenReturn("other-model");
            assertThat(search.search(admin,"return policy")).isEmpty();
            when(ai.embeddingModel()).thenReturn("fixture");
            var queued=docs.upload(user,upload("Still queued"),"PUBLIC",latest.id());
            docs.withdraw(user,latest.id());
            worker.process(job(jdbc,queued.id()));
            worker.process(two);
            assertThat(search.search(admin,"return policy")).isEmpty();
        }
    }

    private long job(JdbcTemplate jdbc,UUID id) {
        return jdbc.queryForObject("""
                select e.aggregate_id from outbox_events e join documents d on d.indexing_id=e.aggregate_id
                where e.event_type='document.uploaded' and d.id=?
                """,Long.class,id);
    }

    private MockMultipartFile upload(String text) throws Exception {
        return new MockMultipartFile("file","Return Policy.pdf","application/pdf",PolicyTest.pdf(text));
    }
}

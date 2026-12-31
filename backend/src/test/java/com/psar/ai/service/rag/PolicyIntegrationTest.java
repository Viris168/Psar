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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PolicyIntegrationTest {
    @Test void publishReplayFailReplaceAndWithdraw(@TempDir Path folder) throws Exception {
        try (var redis=new org.testcontainers.containers.GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
             var postgres=new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            redis.start();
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
            var catalog=mock(com.psar.catalog.service.CategoryService.class);
            var calls=new java.util.concurrent.atomic.AtomicInteger();
            var search=new HybridRetriever(new NamedParameterJdbcTemplate(jdbc),i->admin,
                    s->{ calls.incrementAndGet(); return vector; },ai,catalog);
            var v1=docs.upload(user,upload("Seven days"),"PUBLIC",null);
            long one=job(jdbc,v1.id());
            assertThat(search.search(admin,"return policy")).isEmpty();
            // Keep one worker inside the external call while another receives the same event.
            var claimed=new CountDownLatch(1);
            var release=new CountDownLatch(1);
            var slow=new PolicyWorker(docs,mapper,jdbc,text->{
                claimed.countDown();
                try {
                    if (!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Worker timed out");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return vector;
            },ai,tx);
            try (var pool=Executors.newSingleThreadExecutor()) {
                var first=pool.submit(()->slow.process(one));
                try {
                    assertThat(claimed.await(10,TimeUnit.SECONDS)).isTrue();
                    worker.process(one);
                    assertThat(search.search(admin,"return policy")).isEmpty();
                } finally {
                    release.countDown();
                }
                first.get(10,TimeUnit.SECONDS);
            }
            worker.process(one);
            var ref=search.search(admin,"return policy").getFirst().source();
            ReflectionTestUtils.setField(search,"parallel",true);
            assertThat(search.search(admin,"return policy").getFirst().source()).isEqualTo(ref);
            ReflectionTestUtils.setField(search,"parallel",false);
            var store=new com.psar.ai.service.memory.MemoryCache.Redis(redis.getHost(),redis.getFirstMappedPort());
            search.configureCache(store,mapper,true);
            String query="return policy";
            String key=PolicyCache.key(admin,ai.embeddingModel(),query);
            var expected=search.search(admin,query);
            int cold=calls.get();
            try (var client=new redis.clients.jedis.Jedis(redis.getHost(),redis.getFirstMappedPort())) {
                assertThat(client.ttl(key+":embedding")).isPositive();
                assertThat(client.keys(key+":refs:*")).hasSize(1);
                assertThat(search.search(admin,query)).isEqualTo(expected);
                assertThat(calls.get()).isEqualTo(cold);
                assertThatThrownBy(()->search.search(new Actor(user,Actor.Role.STAFF),query))
                        .isInstanceOf(com.psar.common.exception.ForbiddenException.class);
                assertThatThrownBy(()->search.search(new Actor(user+1,Actor.Role.ADMIN),query))
                        .isInstanceOf(com.psar.common.exception.ForbiddenException.class);
                when(catalog.activeTree()).thenReturn(java.util.List.of(
                        new com.psar.catalog.dto.response.CategoryTreeResponse("N","Notebook","",null,java.util.List.of())));
                assertThat(search.search(admin,query)).isEqualTo(expected);
                assertThat(client.keys(key+":refs:*")).hasSize(2);
                assertThat(calls.get()).isEqualTo(cold);
                for (String k:client.keys(key+"*")) client.setex(k,10,"{broken");
                assertThat(search.search(admin,query)).isEqualTo(expected);
                assertThat(calls.get()).isEqualTo(cold+1);
                for (String k:client.keys(key+"*")) client.expire(k,0);
                try (var pool=Executors.newVirtualThreadPerTaskExecutor()) {
                    var requests=java.util.stream.IntStream.range(0,6)
                            .mapToObj(i->pool.submit(()->search.search(admin,query))).toList();
                    for (var request:requests) assertThat(request.get()).isEqualTo(expected);
                }
                assertThat(calls.get()).isGreaterThan(cold+1);
            }
            redis.stop();
            assertThat(search.search(admin,query)).isEqualTo(expected);
            redis.start();
            search.configureCache(new com.psar.ai.service.memory.MemoryCache.Redis(
                    redis.getHost(),redis.getFirstMappedPort()),mapper,true);
            assertThat(search.search(admin,query)).isEqualTo(expected);
            jdbc.update("update documents set audience='INTERNAL' where id=?",v1.id());
            assertThat(search.search(admin,query)).isEmpty();
            assertThat(search.candidates(admin,"return policy",PolicyText.terms("return policy"))).isEmpty();
            assertThat(search.passage(ref)).isEmpty();
            jdbc.update("update documents set audience='PUBLIC' where id=?",v1.id());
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
            var mismatch=docs.upload(user,upload("Wrong model"),"PUBLIC",latest.id());
            when(ai.embeddingModel()).thenReturn("other-model");
            worker.process(job(jdbc,mismatch.id()));
            assertThat(jdbc.queryForObject("select error_code from documents where id=?",String.class,mismatch.id()))
                    .isEqualTo("MODEL_CHANGED");
            assertThat(search.search(admin,"return policy")).isEmpty();
            when(ai.embeddingModel()).thenReturn("fixture");
            assertThat(search.passage(ref)).isEmpty();
            assertThat(search.search(admin,"return policy").getFirst().source().documentId()).isEqualTo(latest.id());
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

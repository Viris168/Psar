package com.psar.ai;

import com.psar.ai.config.AiProperties;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiMigrationTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void migrate_freshOrPopulatedV13_enforcesChatAndVectorConstraints(boolean upgrade) {
        try (var pg = new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            pg.start();
            var db = new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
            var jdbc = new JdbcTemplate(db);
            String userSql = "insert into users(email,password_hash,role) values (?, 'fixture', 'ADMIN') returning id";
            if (upgrade) {
                Flyway.configure().dataSource(db).target("13").load().migrate();
                jdbc.queryForObject(userSql, Long.class, "owner@psar.test");
            }
            var migration = Flyway.configure().dataSource(db).target("16").load();
            assertThat(migration.migrate().migrationsExecuted).isEqualTo(upgrade ? 3 : 16);
            assertThat(migration.migrate().migrationsExecuted).isZero();
            if (!upgrade) jdbc.queryForObject(userSql, Long.class, "owner@psar.test");
            Long owner = jdbc.queryForObject("select id from users where email='owner@psar.test'", Long.class);
            jdbc.update("""
                    insert into ai_memory_items(id,user_id,actor_role,kind,consent_revision,revision,value_text,expires_at)
                    values (gen_random_uuid(),?,'ADMIN','BRAND',1,2,'Lenovo',now()+interval '1 day')
                    """, owner);
            var semantic = Flyway.configure().dataSource(db).target("17").load();
            assertThat(semantic.migrate().migrationsExecuted).isOne();
            assertThat(semantic.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("""
                    select semantic_data->>'value' from ai_memory_items
                    where value_text is null and revision=2 and semantic_data->>'key'='preferred_brand'
                    """, String.class)).isEqualTo("Lenovo");
            assertThatThrownBy(() -> jdbc.update("update ai_memory_items set semantic_data='{}'::jsonb"))
                    .isInstanceOf(DataIntegrityViolationException.class);
            Long other = jdbc.queryForObject(userSql, Long.class, "other@psar.test");
            UUID chat = jdbc.queryForObject("insert into chat_conversations(user_id) values (?) returning id",
                    UUID.class, owner);
            UUID turn = UUID.randomUUID();
            String message = """
                    insert into chat_messages(conversation_id,client_message_id,role,actor_role,language,status)
                    values (?,?,'USER','ADMIN','km','COMPLETED')
                    """;
            jdbc.update(message, chat, turn);
            assertThatThrownBy(() -> jdbc.update(message, chat, turn)).isInstanceOf(DataIntegrityViolationException.class);
            String action = """
                    insert into ai_pending_actions(conversation_id,user_id,client_message_id,action_type,payload,expires_at)
                    values (?,?,?,'CREATE_PURCHASE_ORDER','{}',now()+interval '5 minutes')
                    """;
            assertThatThrownBy(() -> jdbc.update(action, chat, other, turn))
                    .isInstanceOf(DataIntegrityViolationException.class);
            jdbc.update(action, chat, owner, turn);
            assertThatThrownBy(() -> jdbc.update(action, chat, owner, turn))
                    .isInstanceOf(DataIntegrityViolationException.class);

            UUID doc = jdbc.queryForObject("""
                    insert into documents(file_name,storage_key,uploaded_by,audience,embedding_model)
                    values ('demo.pdf','private/demo',?,'PUBLIC','fixture') returning id
                    """, UUID.class, owner);
            String chunk = """
                    insert into vector_store(content,metadata,embedding)
                    values ('demo',jsonb_build_object('documentId',?,'chunkIndex',0),array_fill(1::real, array[?])::vector)
                    """;
            assertThatThrownBy(() -> jdbc.update(chunk, doc, 767))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class)
                    .hasMessageContaining("768");
            jdbc.update(chunk, doc, AiProperties.EMBEDDING_DIMENSIONS);
            assertThatThrownBy(() -> jdbc.update(chunk, doc, AiProperties.EMBEDDING_DIMENSIONS))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("select vector_dims(embedding) from vector_store where document_id=?",
                    Integer.class, doc)).isEqualTo(768);

            var publication = Flyway.configure().dataSource(db).target("19").load();
            assertThat(publication.migrate().migrationsExecuted).isEqualTo(2);
            assertThat(publication.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("""
                    select v.terms @@ to_tsquery('simple','demo') and vector_dims(v.embedding)=768
                      and d.pipeline is null and not d.is_current
                    from vector_store v join documents d on d.id=v.document_id where d.id=?
                    """, Boolean.class, doc)).isTrue();
            assertThat(jdbc.queryForObject("""
                    select count(*) from pg_indexes where tablename='vector_store'
                      and indexname in ('idx_policy_terms','idx_policy_codes') and indexdef like '%USING gin%'
                    """, Integer.class)).isEqualTo(2);

            var ledger = Flyway.configure().dataSource(db).target("20").load();
            assertThat(ledger.migrate().migrationsExecuted).isOne();
            ledger.validate();
            assertThat(ledger.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("select count(*) from ai_usage", Long.class)).isZero();
            assertThat(jdbc.queryForObject("select user_id from chat_conversations where id=?", Long.class, chat))
                    .isEqualTo(owner);
        }
    }
}

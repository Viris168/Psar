package com.psar.messaging;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

class MessagingMigrationTest {
    @Test
    void migrate_populatedV12_preservesOrdersAndInboxWithoutBackfill() {
        try (var pg = new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            pg.start();
            var db = new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
            Flyway.configure().dataSource(db).target("12").load().migrate();
            var jdbc = new JdbcTemplate(db);
            Long user = jdbc.queryForObject("""
                    insert into users(email,password_hash,role) values ('upgrade@psar.test','fixture','CUSTOMER')
                    returning id
                    """, Long.class);
            Long order = jdbc.queryForObject("""
                    insert into orders(user_id,status,payment_method,delivery_type,receiver_name,receiver_phone,
                                       province,shipping_address,subtotal,delivery_fee,total_amount)
                    values (?, 'CONFIRMED','CASH_ON_DELIVERY','CITY','Test','123','Phnom Penh','Test',10,0,10)
                    returning id
                    """, Long.class, user);
            Long notification = jdbc.queryForObject("""
                    insert into notifications(user_id,type,title,message) values (?,'NEW_ORDER','test','before')
                    returning id
                    """, Long.class, user);
            var result = Flyway.configure().dataSource(db).target("13").load().migrate();
            assertThat(result.migrationsExecuted).isOne();
            assertThat(jdbc.queryForObject("select status from orders where id=?", String.class, order))
                    .isEqualTo("CONFIRMED");
            assertThat(jdbc.queryForObject("select message from notifications where id=?", String.class, notification))
                    .isEqualTo("before");
            assertThat(jdbc.queryForObject("select count(*) from outbox_events", Integer.class)).isZero();
        }
    }
}

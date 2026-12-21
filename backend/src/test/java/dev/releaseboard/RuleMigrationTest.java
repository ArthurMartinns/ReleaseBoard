package dev.releaseboard;

import java.sql.DriverManager;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RuleMigrationTest {
    @Test void preservesExistingConfigurationsWithoutAttributingVersionsToOldReports() throws Exception {
        String url = "jdbc:h2:mem:rule-migration";
        try (var connection = DriverManager.getConnection(url, "sa", "");
             var sql = connection.createStatement()) {
            var config = Flyway.configure().dataSource(url, "sa", "").placeholders(Map.of("jsonType", "json"));
            config.target("6").load().migrate();
            sql.execute("""
                insert into rb_repository (name, github, rules)
                values ('a:repo','org/repo',JSON '[{"pattern":"src/**","source":"CI","check":"auth"}]'),
                       ('b:repo',null,JSON '[{"pattern":"docs/**","source":"CI","check":"docs"}]')
                """);
            sql.execute("""
                insert into rb_evaluation(id, username, recorded_at, repository, pr_number, checks, pending, snapshot)
                values (1,'a',current_timestamp,'repo',1,0,0,JSON '{}')
                """);
            config.target("latest").load().migrate();
            try (var rows = sql.executeQuery("select * from rb_rule_version order by repository_id")) {
                for (String check : java.util.List.of("auth", "docs")) {
                    assertTrue(rows.next());
                    assertEquals(1, rows.getLong("revision"));
                    assertTrue(rows.getString("rules").contains(check));
                    assertNull(rows.getString("author"));
                    assertNull(rows.getTimestamp("recorded_at"));
                    assertEquals(check.equals("auth") ? "org/repo" : null, rows.getString("github"));
                }
                assertFalse(rows.next());
            }
            try (var rows = sql.executeQuery("select rule_version_id from rb_evaluation")) {
                assertTrue(rows.next());
                assertNull(rows.getObject(1));
            }
        }
    }
}

package dev.releaseboard;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.Properties;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Explicit, one-time import of a stopped ReleaseBoard database copy.
@EnabledIfEnvironmentVariable(named="RB_H2_BACKUP", matches=".+")
class LegacyImportTest {
    @Test void copyToEmptyPostgres() throws Exception {
        var config = new Properties();
        try (var file = Files.newInputStream(Path.of("data/postgres.properties"))) {
            config.load(file);
        }
        String url = "jdbc:postgresql://127.0.0.1:55432/releaseboard";
        String password = config.getProperty("DB_PASSWORD");
        var path = Path.of(System.getenv("RB_H2_BACKUP")).toAbsolutePath();
        try (var source = DriverManager.getConnection("jdbc:h2:file:" + path +
                    ";IFEXISTS=TRUE;ACCESS_MODE_DATA=r", "releaseboard", "releaseboard")) {
            Flyway.configure().dataSource(url,"releaseboard",password)
                    .placeholders(java.util.Map.of("jsonType","jsonb")).load().migrate();
            try (var dest = DriverManager.getConnection(url, "releaseboard", password)) {
                dest.setAutoCommit(false);
                try (var sql = dest.createStatement()) {
                    sql.execute("lock table local_account, rb_repository, rb_evaluation in access exclusive mode");
                    copy(source,dest,"local_account","id,username,password_hash",0);
                    copy(source,dest,"rb_repository","name,rules",2);
                    sql.execute("insert into rb_rule_version (repository_id, revision, rules, github) " +
                            "select name, rule_version, rules, github from rb_repository");
                    copy(source,dest,"rb_evaluation","id,username,recorded_at,repository,pr_number,checks,pending,snapshot",8);
                    // Hibernate uses pooled sequences with allocationSize 50.
                    for (String table : new String[]{"local_account","rb_evaluation"}) {
                        try (var ids = sql.executeQuery("select coalesce(max(id),0) from " + table)) {
                            ids.next();
                            long next = ids.getLong(1) + 50;
                            try (var sequence = dest.createStatement()) {
                                sequence.execute("alter sequence " + table + "_seq restart with " + next);
                            }
                        }
                    }
                    dest.commit();
                } catch (Throwable error) {
                    dest.rollback();
                    throw error;
                }
            }
        }
    }

    private void copy(Connection source, Connection dest, String table, String columns, int json) throws Exception {
        try (var query = source.createStatement(); var check = dest.createStatement();
             var rows = query.executeQuery("select " + columns + " from " + table)) {
            try (var count = check.executeQuery("select count(*) from " + table)) {
                count.next();
                assertEquals(0, count.getLong(1), "Destino não vazio: " + table);
            }
            String[] fields = columns.split(",");
            var values = new java.util.StringJoiner(",");
            var comparisons = new java.util.StringJoiner(" and ");
            for (int i=0;i<fields.length;i++) {
                String param = i+1==json ? "cast(? as jsonb)" : "?";
                values.add(param);
                comparisons.add(fields[i]+" is not distinct from "+param);
            }
            int total=0;
            try (var insert=dest.prepareStatement("insert into "+table+" ("+columns+") values ("+values+")");
                 var verify=dest.prepareStatement("select 1 from "+table+" where "+comparisons)) {
                while (rows.next()) {
                    for (int n=1;n<=fields.length;n++) {
                        Object value = n==json ? rows.getString(n) :
                                fields[n-1].equals("recorded_at") ? rows.getObject(n,OffsetDateTime.class) : rows.getObject(n);
                        insert.setObject(n,value);
                        verify.setObject(n,value);
                    }
                    assertEquals(1,insert.executeUpdate());
                    try (var found=verify.executeQuery()) {
                        if (!found.next()) throw new SQLException("Divergência em " + table);
                    }
                    total++;
                }
            }
            System.out.println("Conferidos " + table + ": " + total);
        }
    }
}

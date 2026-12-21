package dev.releaseboard;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "rb_repository")
class RepositoryConfig {
    @Id
    private String name;

    @Column(length=140)
    private String github;

    @Column(nullable = false)
    private long ruleVersion = 1;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<Evidence.Rule> rules;

    protected RepositoryConfig() {}

    RepositoryConfig(String name, List<Evidence.Rule> rules, String github) {
        this.name = name;
        this.rules = List.copyOf(rules);
        this.github = github;
    }

    String github() { return github; }

    long version() { return ruleVersion; }

    void revise(List<Evidence.Rule> rules, String github) {
        this.rules = List.copyOf(rules);
        this.github = github;
        ruleVersion++;
    }

    String shortName() {
        return name.substring(name.indexOf(':') + 1);
    }

    List<Evidence.Rule> rules() {
        return rules;
    }
}

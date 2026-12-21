package dev.releaseboard;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.repository.Repository;

@Entity
@Immutable
@Table(name = "rb_rule_version")
class RuleVersion {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String repositoryId;
    private long revision;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<Evidence.Rule> rules;
    @Column(length = 140)
    private String github;
    private String author;
    private Instant recordedAt;

    protected RuleVersion() {}

    RuleVersion(String repositoryId, RepositoryConfig config, String author) {
        this.repositoryId = repositoryId;
        this.revision = config.version();
        this.rules = List.copyOf(config.rules());
        this.github = config.github();
        this.author = author;
        this.recordedAt = Instant.now();
    }

    record Detail(long version, String author, Instant recordedAt, String github, List<Evidence.Rule> rules) {}

    Detail detail() {
        return new Detail(revision, author, recordedAt, github, rules);
    }
}

interface RuleVersions extends Repository<RuleVersion, Long> {
    RuleVersion save(RuleVersion version);
    Optional<RuleVersion> findByRepositoryIdAndRevision(String repositoryId, long revision);
    List<RuleVersion> findByRepositoryIdOrderByRevisionDesc(String repositoryId);
}

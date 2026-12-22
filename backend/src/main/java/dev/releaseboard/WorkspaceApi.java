package dev.releaseboard;

import jakarta.persistence.*;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.repository.CrudRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Entity
@Table(name="rb_evaluation", indexes=@Index(columnList="username,id"))
class Evaluation {
    @Id @GeneratedValue Long id;
    @Column(nullable=false) String username;
    Instant recordedAt;
    String repository;
    int prNumber;
    int checks;
    int pending;
    int exempted;
    // Última observação do monitor. O relatório salvo permanece no snapshot.
    @Column(length=12)
    String githubState;
    @Column(length=20)
    String githubChange;
    Instant githubCheckedAt;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rule_version_id", updatable = false)
    RuleVersion ruleVersion;
    @JdbcTypeCode(SqlTypes.JSON)
    Snapshot snapshot;

    record Snapshot(Evidence.PullRequest pr, RepositoryApi.Report report, boolean githubVerified) {}

    protected Evaluation() {}

    Evaluation(String username, Evidence.PullRequest pr, RepositoryApi.Report report, RuleVersion ruleVersion) {
        this.username = username;
        this.ruleVersion = ruleVersion;
        recordedAt = Instant.now();
        repository = report.repository();
        prNumber = pr.number();
        checks = report.findings().size();
        for (var finding : report.findings()) {
            switch (finding.state()) {
                case NOT_APPLICABLE -> exempted++;
                case FAILED, MISSING, UNAVAILABLE -> pending++;
                case PASSED -> {}
            }
        }
        snapshot = new Snapshot(pr, report, pr.github() != null);
    }
}

interface Evaluations extends CrudRepository<Evaluation, Long> {
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically=true, flushAutomatically=true)
    @org.springframework.data.jpa.repository.Query("""
        update Evaluation e set e.githubState = :state, e.githubCheckedAt = :checkedAt, e.githubChange = :change
        where e.id = :id and e.username = :username
          and (e.githubCheckedAt is null or e.githubCheckedAt <= :checkedAt)
        """)
    int observe(Long id, String username, String state, Instant checkedAt, String change);
    @org.springframework.data.jpa.repository.Query("""
        select e from Evaluation e where e.username = :username and e.id in
          (select max(r.id) from Evaluation r where r.username = :username group by r.repository, r.prNumber)
        order by e.id desc
        """)
    List<Evaluation> latest(String username);
    @org.springframework.data.jpa.repository.Query("""
        select e from Evaluation e where e.username = :username and e.id in
          (select max(r.id) from Evaluation r where r.username = :username
           and r.repository = :repository and r.prNumber in :numbers group by r.prNumber)
        """)
    List<Evaluation> latestForPage(String username, String repository, List<Integer> numbers);
    record Summary(Long id, String repository, int prNumber, Instant recordedAt, int checks, int pending, int exempted) {}
    List<Summary> findByUsernameOrderByIdDesc(String username);
    Optional<Evaluation> findByIdAndUsername(Long id, String username);
    Optional<Evaluation> findFirstByUsernameAndRepositoryAndPrNumberAndIdLessThanOrderByIdDesc(
            String username, String repository, int prNumber, Long id);
}

@RestController
class WorkspaceApi {
    private final Repositories repositories;
    private final Evaluations evaluations;

    WorkspaceApi(Repositories repositories, Evaluations evaluations) {
        this.repositories = repositories;
        this.evaluations = evaluations;
    }

    record Repo(String name, List<Evidence.Rule> rules, String github, long version) {}

    @GetMapping("/api/repositories")
    List<Repo> repositories(Principal owner) {
        return repositories.findByNameStartingWithOrderByName(owner.getName() + ":")
                .stream().map(r -> new Repo(r.shortName(), r.rules(), r.github(), r.version())).toList();
    }

    @GetMapping("/api/history")
    List<Evaluations.Summary> history(Principal owner) {
        return evaluations.findByUsernameOrderByIdDesc(owner.getName());
    }

    record Previous(Long id, Instant recordedAt, List<Evidence.Finding> findings, Evidence.GitHub github) {}
    record Detail(Evidence.PullRequest pr, RepositoryApi.Report report, String author,
                  Instant recordedAt, Previous previous, boolean githubVerified, RuleVersion.Detail ruleVersion) {}

    @GetMapping("/api/history/{id}")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    Detail detail(@PathVariable Long id, Principal owner) {
        var current = evaluations.findByIdAndUsername(id, owner.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var previous = evaluations.findFirstByUsernameAndRepositoryAndPrNumberAndIdLessThanOrderByIdDesc(
                        owner.getName(), current.repository, current.prNumber, id)
                .map(e -> new Previous(e.id, e.recordedAt, e.snapshot.report().findings(), e.snapshot.pr().github()))
                .orElse(null);
        return new Detail(current.snapshot.pr(), current.snapshot.report(), current.username,
                current.recordedAt, previous, current.snapshot.githubVerified(),
                current.ruleVersion == null ? null : current.ruleVersion.detail());
    }
}

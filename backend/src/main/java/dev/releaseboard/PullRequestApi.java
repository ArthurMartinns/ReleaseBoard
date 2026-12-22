package dev.releaseboard;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.releaseboard.Evidence.*;

@RestController
class PullRequestApi {
    private final Evaluations evaluations;
    private final Repositories repositories;
    private final GitHubApi github;

    PullRequestApi(Evaluations evaluations, Repositories repositories, GitHubApi github) {
        this.evaluations = evaluations;
        this.repositories = repositories;
        this.github = github;
    }

    record Check(String check, Source source, State state) {}
    record Review(long id, String repository, int prNumber, Instant recordedAt, String project,
                  String title, String file, List<Check> results, boolean rulesChanged,
                  int uncovered, String githubState, Instant githubCheckedAt, String githubChange) {}

    @GetMapping("/api/pull-requests")
    List<Review> latest(Principal owner) {
        String user = owner.getName();
        Map<String, RepositoryConfig> configs = repositories.findByNameStartingWithOrderByName(user + ":")
                .stream().collect(Collectors.toMap(RepositoryConfig::shortName, r -> r));
        return evaluations.latest(user).stream().map(e -> {
            var pr = e.snapshot.pr();
            var origin = pr.github();
            var findings = e.snapshot.report().findings();
            var config = configs.get(e.repository);
            var applied = findings.stream().map(Finding::rule).collect(Collectors.toSet());
            boolean changed = config == null || !applied.equals(config.rules().stream()
                    .filter(rule -> pr.files().stream().anyMatch(rule::matches)).collect(Collectors.toSet()));
            var checks = findings.stream().map(f -> new Check(f.rule().check(), f.rule().source(), f.state())).toList();
            var covered = findings.stream().flatMap(f -> f.matchedFiles().stream()).collect(Collectors.toSet());
            return new Review(e.id, e.repository, e.prNumber, e.recordedAt,
                    origin == null ? null : origin.repository(), origin == null ? null : origin.title(),
                    pr.files().isEmpty() ? null : pr.files().getFirst(), checks, changed,
                    pr.files().size() - covered.size(), e.githubState, e.githubCheckedAt, e.githubChange);
        }).toList();
    }

    record Request(String name, String project, int page) {}
    record Live(GitHubApi.Item pull, Long reviewId, String change, GitHubApi.Lifecycle state) {
        Live(GitHubApi.Item pull, Long reviewId, String change) {
            this(pull, reviewId, change, GitHubApi.Lifecycle.OPEN);
        }
    }

    @PostMapping("/api/github/monitor/{id}")
    Live inspect(@PathVariable Long id, Principal owner) {
        String user = owner.getName();
        var saved = evaluations.findByIdAndUsername(id, user)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var origin = saved.snapshot.pr().github();
        if (origin == null) throw new GitHubApi.Failure(409, "Essa avaliação é manual.");
        var config = repositories.findById(user + ":" + saved.repository)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!origin.repository().equalsIgnoreCase(config.github()))
            throw new GitHubApi.Failure(409, "Confira o projeto vinculado antes de consultar o PR.");
        var checkedAt = Instant.now();
        var status = github.status(origin.repository(), saved.prNumber, user);
        var live = status.state() == GitHubApi.Lifecycle.OPEN ? compare(config.github(), status.pull(), saved)
                : new Live(status.pull(), saved.id, null, status.state());
        observe(saved, status.state(), checkedAt, live.change());
        return live;
    }

    private void observe(Evaluation saved, GitHubApi.Lifecycle state, Instant checkedAt, String change) {
        if (evaluations.observe(saved.id, saved.username, state.name(), checkedAt, change) == 0)
            throw new GitHubApi.Failure(409, "Há uma consulta mais recente. Sincronize novamente.");
    }

    @PostMapping("/api/github/monitor")
    List<Live> monitor(@RequestBody Request input, Principal owner) {
        String user = owner.getName();
        if (input.name() == null || !input.name().matches("[a-zA-Z0-9_-]{1,255}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var repo = repositories.findById(user + ":" + input.name())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (repo.github() == null || !repo.github().equalsIgnoreCase(input.project()))
            throw new GitHubApi.Failure(409, "O vínculo mudou. Recarregue a página.");
        var checkedAt = Instant.now();
        var page = github.browse(repo.github(), input.page(), user);
        if (page.isEmpty()) return List.of();
        var numbers = page.stream().map(GitHubApi.Item::number).toList();
        var reviews = evaluations.latestForPage(user, repo.shortName(), numbers).stream()
                .collect(Collectors.toMap(e -> e.prNumber, e -> e));
        return page.stream().map(pull -> {
            var saved = reviews.get(pull.number());
            var live = compare(repo.github(), pull, saved);
            if (live.reviewId() != null && (!"OPEN".equals(saved.githubState)
                    || !java.util.Objects.equals(saved.githubChange, live.change())))
                observe(saved, GitHubApi.Lifecycle.OPEN, checkedAt, live.change());
            return live;
        }).toList();
    }

    private Live compare(String project, GitHubApi.Item pull, Evaluation saved) {
        return compare(project, pull, saved, null);
    }

    Live compare(String project, GitHubApi.Item pull, Evaluation saved, PullRequest refreshed) {
        if (saved == null) return new Live(pull, null, null);
        var pr = saved.snapshot.pr();
        var origin = pr.github();
        if (origin == null || !project.equalsIgnoreCase(origin.repository()))
            return new Live(pull, null, null);
        if (!saved.snapshot.githubVerified()) return new Live(pull, saved.id, "LEGACY");
        if (!origin.sha().equals(pull.sha())) return new Live(pull, saved.id, "HEAD");
        if (!pull.baseSha().equals(origin.baseSha())) return new Live(pull, saved.id, "BASE");
        var ci = saved.snapshot.report().findings().stream()
                .filter(f -> f.rule().source() == Source.CI).toList();
        if (ci.isEmpty()) return new Live(pull, saved.id, null);
        try {
            var current = refreshed == null ? github.refreshChecks(pr, saved.username) : refreshed;
            var results = Evidence.evaluate(ci.stream().map(Finding::rule).toList(), current);
            return new Live(pull, saved.id, ci.equals(results) ? null : "CI");
        } catch (GitHubApi.Failure unavailable) {
            return new Live(pull, saved.id, "UNAVAILABLE");
        }
    }
}

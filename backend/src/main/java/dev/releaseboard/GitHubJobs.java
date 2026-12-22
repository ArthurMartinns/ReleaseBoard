package dev.releaseboard;

import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import static dev.releaseboard.Evidence.*;

@Service
class GitHubJobs {
    private final GitHubHooks hooks;
    private final JdbcTemplate db;
    private final Repositories repositories;
    private final Evaluations evaluations;
    private final GitHubApi github;
    private final CheckPublisher publisher;
    private final PullRequestApi monitor;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(GitHubJobs.class);

    GitHubJobs(GitHubHooks hooks, JdbcTemplate db, Repositories repositories, Evaluations evaluations,
               GitHubApi github, CheckPublisher publisher, PullRequestApi monitor) {
        this.monitor = monitor;
        this.hooks = hooks;
        this.db = db;
        this.repositories = repositories;
        this.evaluations = evaluations;
        this.github = github;
        this.publisher = publisher;
    }

    record Job(String id, int number, int attempts) {}

    @Scheduled(fixedDelayString = "${rb.jobs.delay:2000}", initialDelayString = "${rb.jobs.delay:2000}")
    void process() {
        if (!hooks.enabled()) return;
        long now = System.currentTimeMillis();
        var jobs = db.query("""
                select delivery,pr,attempts from rb_github_job
                where binding=? and finished is null and due<=? order by due limit 10
                """, (rs,i) -> new Job(rs.getString(1), rs.getInt(2), rs.getInt(3)), hooks.binding, now);
        for (var job : jobs) {
            try {
                sync(job.number());
                db.update("update rb_github_job set finished=? where delivery=?", System.currentTimeMillis(), job.id());
            } catch (Exception error) {
                int attempt = job.attempts() + 1;
                long retry = System.currentTimeMillis() + (15000L << attempt);
                db.update("update rb_github_job set attempts=?,due=?,finished=? where delivery=?",
                        attempt, retry, attempt >= 6 ? System.currentTimeMillis() : null, job.id());
                log.warn("GitHub PR #{} tentativa {}/6: {}", job.number(), attempt,
                        error instanceof GitHubApi.Failure f ? f.status : error.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(fixedDelay = 86400000)
    void cleanup() {
        if (hooks.enabled()) db.update("delete from rb_github_job where finished < ?",
                System.currentTimeMillis() - 7L * 86400000);
    }

    private void sync(int number) throws Exception {
        String key = hooks.account + ":" + hooks.local;
        var config = repositories.findById(key).orElse(null);
        if (config == null || !hooks.project.equalsIgnoreCase(config.github())) return;
        var saved = evaluations.latestForPage(hooks.account, hooks.local, List.of(number)).stream()
                .filter(e -> e.snapshot.pr().github() != null &&
                        hooks.project.equalsIgnoreCase(e.snapshot.pr().github().repository()))
                .findFirst().orElse(null);
        if (saved == null && !hooks.publish) return;
        var start = Instant.now();
        var status = github.status(hooks.project, number, hooks.account);
        boolean open = status.state() == GitHubApi.Lifecycle.OPEN;
        if (!open) db.update("delete from rb_check_result where binding=? and pr=?", hooks.binding, number);
        var current = open && hooks.publish
                ? github.read("https://github.com/" + hooks.project + "/pull/" + number, hooks.account) : null;
        if (current != null && (!current.github().sha().equals(status.pull().sha())
                || !Objects.equals(current.github().baseSha(), status.pull().baseSha())))
            throw new IllegalStateException("Revisão alterada durante a sincronização");
        if (saved != null) {
            String change = open ? monitor.compare(hooks.project, status.pull(), saved, current).change() : null;
            if (evaluations.observe(saved.id, hooks.account, status.state().name(), start, change) == 0)
                throw new IllegalStateException("Consulta concorrente");
        }
        if (current == null) return;
        var result = assess(config.rules(), current, saved);
        var sha = current.github().sha();
        if (!db.queryForList("""
                select 1 from rb_check_result where binding=? and pr=? and sha=? and conclusion=? and summary=?
                """, hooks.binding, number, sha, result.conclusion(), result.summary()).isEmpty()) return;
        if (repositories.findById(key).orElseThrow().version() != config.version())
            throw new IllegalStateException("Regras alteradas");
        publisher.send(hooks.project, hooks.account, number, sha, result);
        if (db.update("update rb_check_result set sha=?,conclusion=?,summary=? where binding=? and pr=?",
                sha, result.conclusion(), result.summary(), hooks.binding, number) == 0)
            db.update("insert into rb_check_result(binding,pr,sha,conclusion,summary) values(?,?,?,?,?)",
                    hooks.binding, number, sha, result.conclusion(), result.summary());
        if (repositories.findById(key).orElseThrow().version() != config.version())
            throw new IllegalStateException("Regras alteradas durante a publicação");
    }

    record ResultCheck(String conclusion, String summary) {}

    static ResultCheck assess(List<Rule> rules, PullRequest current, Evaluation saved) {
        var findings = Evidence.evaluate(rules, current);
        if (saved != null && saved.snapshot.githubVerified()) {
            var old = saved.snapshot.pr();
            var origin = old.github();
            var live = current.github();
            if (origin != null && origin.repository().equalsIgnoreCase(live.repository())
                    && origin.sha().equals(live.sha()) && live.baseSha() != null
                    && live.baseSha().equals(origin.baseSha()) && old.files().equals(current.files())) {
                var manual = new HashMap<Rule,Finding>();
                for (var finding : saved.snapshot.report().findings())
                    if (finding.rule().source() == Source.MANUAL && finding.evidence() != null)
                        manual.put(finding.rule(), finding);
                findings = findings.stream().map(f -> manual.getOrDefault(f.rule(), f)).toList();
            }
        }
        if (findings.isEmpty()) return new ResultCheck("neutral", "Nenhuma regra aplicável.");
        long pending = findings.stream().filter(f -> f.state() != State.PASSED &&
                f.state() != State.NOT_APPLICABLE).count();
        long covered = findings.stream().flatMap(f -> f.matchedFiles().stream()).distinct().count();
        long manualPending = findings.stream().filter(f -> f.rule().source() == Source.MANUAL
                && f.state() != State.PASSED && f.state() != State.NOT_APPLICABLE).count();
        String summary = "%d de %d verificações pendentes. CI: %d. Manuais: %d. Arquivos sem regra: %d.".formatted(
                pending, findings.size(), pending - manualPending, manualPending, current.files().size() - covered);
        return new ResultCheck(pending == 0 ? "success" : "failure", summary);
    }
}

package dev.releaseboard;

import dev.releaseboard.Evidence.*;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/repositories/{name:[a-zA-Z0-9_-]+}")
class RepositoryApi {
    private final GitHubHooks hooks;
    private final Repositories repositories;

    private final Evaluations evaluations;
    private final GitHubApi githubApi;
    private final RuleVersions versions;
    private final TransactionTemplate transaction;

    RepositoryApi(Repositories repositories, Evaluations evaluations, GitHubApi githubApi,
                  RuleVersions versions, TransactionTemplate transaction, GitHubHooks hooks) {
        this.hooks = hooks;
        this.repositories = repositories;
        this.evaluations = evaluations;
        this.githubApi = githubApi;
        this.versions = versions;
        this.transaction = transaction;
    }

    private static class VersionConflict extends RuntimeException {}

    @ExceptionHandler(VersionConflict.class)
    ResponseEntity<?> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "RULE_VERSION_CONFLICT",
                "message", "As regras ou o vínculo mudaram. Confira a versão atual antes de continuar."));
    }

    private void checkVersion(Long expected, long current) {
        if (expected != null && expected != current) throw new VersionConflict();
    }

    @PutMapping
    ResponseEntity<Void> configure(@PathVariable String name, @RequestBody List<Rule> rules,
                   java.security.Principal owner, @RequestParam(required=false) String github,
                   @RequestParam(required=false) Long expectedVersion) {
        validate(rules);
        String id = key(owner, name);
        if (github != null && !github.isBlank() && !GitHubApi.validRepository(github))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        long version = transaction.execute(tx -> {
            var config = repositories.findLockedByName(id).orElse(null);
            checkVersion(expectedVersion, config == null ? 0 : config.version());
            String project = github == null && config != null ? config.github() : github;
            if (project != null && project.isBlank()) project = null;
            if (config == null) {
                try {
                    config = repositories.save(new RepositoryConfig(id, rules, project));
                    versions.save(new RuleVersion(id, config, owner.getName()));
                } catch (org.springframework.dao.DataIntegrityViolationException duplicate) {
                    // Duas criações podem disputar a mesma chave antes de existir uma linha para bloquear.
                    throw new VersionConflict();
                }
            } else {
                if (config.rules().equals(rules) && Objects.equals(project, config.github()))
                    return config.version();
                if (expectedVersion == null)
                    throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED);
                config.revise(rules, project);
                versions.save(new RuleVersion(id, config, owner.getName()));
                hooks.rulesChanged(owner.getName(), name, project);
            }
            return config.version();
        });
        return ResponseEntity.noContent().header("X-Rule-Version", Long.toString(version)).build();
    }

    @GetMapping("/versions")
    List<RuleVersion.Detail> versions(@PathVariable String name, java.security.Principal owner) {
        var history = versions.findByRepositoryIdOrderByRevisionDesc(key(owner, name));
        if (history.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return history.stream().map(RuleVersion::detail).toList();
    }

    private String key(java.security.Principal owner, String name) {
        String key = owner.getName() + ":" + name;
        if (key.length() > 255) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return key;
    }

    private static void validate(List<Rule> rules) {
        if (rules == null || rules.isEmpty() || rules.stream().anyMatch(Objects::isNull)
                || rules.stream().distinct().count() != rules.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    record Report(String repository, int number, List<Finding> findings) {}
    record Preview(List<Rule> rules, PullRequest pr) {}

    @GetMapping
    List<Rule> rules(@PathVariable String name, java.security.Principal owner) {
        return repositories.findById(key(owner, name))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)).rules();
    }

    @PostMapping("/preview")
    Report preview(@PathVariable String name, @RequestBody Preview draft, java.security.Principal owner,
                   @RequestParam(required=false) Long expectedVersion) {
        validate(draft.rules());
        if (draft.pr() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var config = repositories.findById(key(owner,name)).orElse(null);
        if (expectedVersion != null && (config == null || expectedVersion != config.version()
                || !config.rules().equals(draft.rules()))) throw new VersionConflict();
        if (config != null) validateOrigin(config, draft.pr());
        return new Report(name, draft.pr().number(), Evidence.evaluate(draft.rules(), draft.pr()));
    }

    record SavedReport(String repository, int number, List<Finding> findings, Long id, long version) {}

    @PostMapping("/evaluations")
    SavedReport evaluate(@PathVariable String name, @RequestBody PullRequest pr, java.security.Principal owner,
                         @RequestParam(required=false) Long expectedVersion) {
        String id = key(owner, name);
        var config = repositories.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        checkVersion(expectedVersion, config.version());
        validateOrigin(config, pr);
        long checkedVersion = config.version();
        // O acesso ao GitHub fica fora da transação. Só a gravação bloqueia a configuração.
        var verified = pr.github() == null ? pr : verifyGitHub(pr, owner.getName());
        return transaction.execute(tx -> {
            var latest = repositories.findLockedByName(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            checkVersion(checkedVersion, latest.version());
            var version = versions.findByRepositoryIdAndRevision(id, checkedVersion).orElseThrow();
            var report = new Report(name, verified.number(), Evidence.evaluate(latest.rules(), verified));
            var saved = evaluations.save(new Evaluation(owner.getName(), verified, report, version));
            hooks.reviewed(owner.getName(), name, verified);
            return new SavedReport(name, verified.number(), report.findings(), saved.id, checkedVersion);
        });
    }

    private PullRequest verifyGitHub(PullRequest draft, String username) {
        var origin = draft.github();
        if (origin.baseSha() == null)
            throw new GitHubApi.Failure(409, "Esta revisão não tem o SHA da base. Atualize o PR pelo GitHub.");
        var url = "https://github.com/" + origin.repository() + "/pull/" + draft.number();
        var current = githubApi.read(url, username);
        if (!origin.sha().equals(current.github().sha()) || !origin.baseSha().equals(current.github().baseSha())
                || !draft.files().equals(current.files()))
            throw new GitHubApi.Failure(409, "A revisão ou os arquivos mudaram. Atualize o PR e reveja os testes manuais.");
        if (!Objects.equals(draft.ci(), current.ci()) || !origin.unresolved().equals(current.github().unresolved()))
            throw new GitHubApi.Failure(409, "Os checks mudaram. Atualize o PR para conferir os resultados.");
        return new PullRequest(current.number(), current.files(), current.ci(), draft.manual(),
                draft.note(), current.github());
    }

    private void validateOrigin(RepositoryConfig config, PullRequest pr) {
        if (config.github()!=null && pr.github()!=null && !config.github().equalsIgnoreCase(pr.github().repository()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
}

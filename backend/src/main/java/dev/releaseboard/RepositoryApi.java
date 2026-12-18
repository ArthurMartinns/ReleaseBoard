package dev.releaseboard;

import dev.releaseboard.Evidence.*;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/repositories/{name:[a-zA-Z0-9_-]+}")
class RepositoryApi {
    private final Repositories repositories;

    private final Evaluations evaluations;

    RepositoryApi(Repositories repositories, Evaluations evaluations) {
        this.repositories = repositories;
        this.evaluations = evaluations;
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @org.springframework.transaction.annotation.Transactional
    void configure(@PathVariable String name, @RequestBody List<Rule> rules, java.security.Principal owner,
                   @RequestParam(required=false) String github) {
        validate(rules);
        String id = key(owner, name);
        if (github == null) github = repositories.findById(id).map(RepositoryConfig::github).orElse(null);
        else if (github.isBlank()) github = null;
        else if (!GitHubApi.validRepository(github)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        repositories.save(new RepositoryConfig(id, rules, github));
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
    Report preview(@PathVariable String name, @RequestBody Preview draft, java.security.Principal owner) {
        validate(draft.rules());
        if (draft.pr() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        repositories.findById(key(owner,name)).ifPresent(config -> validateOrigin(config,draft.pr()));
        return new Report(name, draft.pr().number(), Evidence.evaluate(draft.rules(), draft.pr()));
    }

    record SavedReport(String repository, int number, List<Finding> findings, Long id) {}

    @PostMapping("/evaluations")
    SavedReport evaluate(@PathVariable String name, @RequestBody PullRequest pr, java.security.Principal owner) {
        var config = repositories.findById(key(owner,name))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        validateOrigin(config,pr);
        var report = new Report(name, pr.number(), Evidence.evaluate(config.rules(), pr));
        var saved = evaluations.save(new Evaluation(owner.getName(), pr, report));
        return new SavedReport(name, pr.number(), report.findings(), saved.id);
    }

    private void validateOrigin(RepositoryConfig config, PullRequest pr) {
        if (config.github()!=null && pr.github()!=null && !config.github().equalsIgnoreCase(pr.github().repository()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
}

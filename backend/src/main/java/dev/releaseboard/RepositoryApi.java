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
    void configure(@PathVariable String name, @RequestBody List<Rule> rules, java.security.Principal owner) {
        validate(rules);
        repositories.save(new RepositoryConfig(key(owner, name), rules));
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
    Report preview(@PathVariable String name, @RequestBody Preview draft) {
        validate(draft.rules());
        if (draft.pr() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return new Report(name, draft.pr().number(), Evidence.evaluate(draft.rules(), draft.pr()));
    }

    record SavedReport(String repository, int number, List<Finding> findings, Long id) {}

    @PostMapping("/evaluations")
    SavedReport evaluate(@PathVariable String name, @RequestBody PullRequest pr, java.security.Principal owner) {
        var report = new Report(name, pr.number(), Evidence.evaluate(rules(name, owner), pr));
        var saved = evaluations.save(new Evaluation(owner.getName(), pr, report));
        return new SavedReport(name, pr.number(), report.findings(), saved.id);
    }
}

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

    RepositoryApi(Repositories repositories) {
        this.repositories = repositories;
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void configure(@PathVariable String name, @RequestBody List<Rule> rules) {
        if (rules.isEmpty() || rules.stream().anyMatch(Objects::isNull)
                || rules.stream().distinct().count() != rules.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        repositories.save(new RepositoryConfig(name, rules));
    }

    record Report(String repository, int number, List<Finding> findings) {}

    @PostMapping("/evaluations")
    Report evaluate(@PathVariable String name, @RequestBody PullRequest pr) {
        var config = repositories.findById(name)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return new Report(name, pr.number(), Evidence.evaluate(config.rules(), pr));
    }
}

package dev.releaseboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
class CheckPublisher {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    private final GitHubTokens tokens;
    private final ObjectMapper mapper;

    CheckPublisher(GitHubTokens tokens, ObjectMapper mapper) {
        this.tokens = tokens;
        this.mapper = mapper;
    }

    void send(String project, String account, int number, String sha, GitHubJobs.ResultCheck result)
            throws IOException, InterruptedException {
        String token = tokens.access(account);
        if (token.isBlank()) throw new GitHubApi.Failure(401, "Conecte a GitHub App.");
        var body = mapper.writeValueAsBytes(Map.of("name", "ReleaseBoard #" + number, "head_sha", sha,
                "status", "completed", "conclusion", result.conclusion(),
                "output", Map.of("title", "Avaliação do PR #" + number, "summary", result.summary())));
        var request = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + project + "/check-runs"))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json").header("Accept", "application/vnd.github+json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        if (status != 201) GitHubApi.check(status);
    }
}

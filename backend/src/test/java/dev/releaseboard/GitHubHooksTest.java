package dev.releaseboard;

import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static dev.releaseboard.Evidence.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:hooks", "spring.flyway.placeholders.jsonType=json",
        "RB_ACCOUNT=alice","RB_REPOSITORY=api","RB_PROJECT=org/api","RB_WEBHOOK_SECRET=test-key",
        "RB_PUBLISH_CHECKS=true","rb.jobs.delay=3600000"})
@AutoConfigureMockMvc
class GitHubHooksTest {
    @Autowired MockMvc http;
    @Autowired GitHubJobs jobs;
    @Autowired GitHubHooks hooks;
    @Autowired JdbcTemplate db;
    @Autowired Repositories repositories;
    @MockitoBean GitHubApi github;
    @MockitoBean CheckPublisher publisher;
    final String sha = "a".repeat(40);
    final String base = "b".repeat(40);
    final Rule rule = new Rule("src/**", Source.MANUAL, "login");
    final PullRequest pr = new PullRequest(42, List.of("src/test"), Map.of(), Map.of(), null,
            new GitHub("org/api", sha, "PR", List.of(), base));

    @Test void signedDeliveryUsesLiveStateAndDeduplicates() throws Exception {
        repositories.save(new RepositoryConfig("alice:api", List.of(rule), "org/api"));
        String payload = """
                {"action":"closed","number":42,"repository":{"full_name":"org/api"}}
                """;
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-key".getBytes(), "HmacSHA256"));
        String signature = "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes()));
        String path = "/api/github/webhook";
        http.perform(post(path).content(payload + " ").header("X-Hub-Signature-256",signature))
                .andExpect(status().isForbidden());
        for (String id : List.of("one","one","two"))
            http.perform(post(path).content(payload).header("X-Hub-Signature-256",signature)
                    .header("X-GitHub-Delivery",id).header("X-GitHub-Event","pull_request"))
                    .andExpect(status().isAccepted());
        assertEquals(2, db.queryForObject("select count(*) from rb_github_job",Integer.class));
        var item = new GitHubApi.Item(42,"PR","author","branch",false,"","main",sha,base);
        when(github.status("org/api",42,"alice")).thenReturn(new GitHubApi.PullStatus(item,GitHubApi.Lifecycle.OPEN));
        when(github.read("https://github.com/org/api/pull/42","alice")).thenReturn(pr);
        jobs.process();
        verify(publisher).send(eq("org/api"),eq("alice"),eq(42),eq(sha),argThat(r -> r.conclusion().equals("failure")));
        assertEquals(2,db.queryForObject("select count(*) from rb_github_job where finished is not null",Integer.class));
        hooks.rulesChanged("bob","api","org/api");
        hooks.rulesChanged("alice","api","org/api");
        assertEquals(1,db.queryForObject("select count(*) from rb_github_job where finished is null",Integer.class));
        when(github.status("org/api",42,"alice")).thenThrow(new GitHubApi.Failure(503,"offline"));
        jobs.process();
        assertEquals(1,db.queryForObject("select attempts from rb_github_job where finished is null",Integer.class));
    }

    @Test void manualResultsRequireSameBase() {
        var rules = List.of(rule);
        var old = new PullRequest(42,pr.files(),Map.of(),Map.of("login",new Result(Outcome.PASSED,"private")),null,pr.github());
        var saved = new Evaluation("alice",old,new RepositoryApi.Report("api",42,evaluate(rules,old)),null);
        assertEquals("success",GitHubJobs.assess(rules,pr,saved).conclusion());
        assertEquals("failure",GitHubJobs.assess(List.of(rule,
                new Rule("src/test",Source.MANUAL,"login")),pr,saved).conclusion());
        var changed = new PullRequest(42,pr.files(),Map.of(),Map.of(),null,
                new GitHub("org/api",sha,"PR",List.of(),"c".repeat(40)));
        assertEquals("failure",GitHubJobs.assess(rules,changed,saved).conclusion());
        assertEquals("neutral",GitHubJobs.assess(List.of(),pr,saved).conclusion());
    }
}

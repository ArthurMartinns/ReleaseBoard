package dev.releaseboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GitHubApiTest {
    final ObjectMapper mapper = new ObjectMapper();
    final String sha = "a".repeat(40);
    final GitHubApi.Request request = new GitHubApi.Request("https://github.com/test/project/pull/7/files","test_token");
    final JsonNode meta = mapper.createObjectNode().put("changed_files",1).put("title","Test")
        .set("head",mapper.createObjectNode().put("sha",sha));
    final JsonNode files = mapper.createArrayNode().add(mapper.createObjectNode()
        .put("filename","new.js").put("previous_filename","old.js"));

    GitHubApiTest() {
        ((com.fasterxml.jackson.databind.node.ObjectNode)meta).putObject("base").put("sha","b".repeat(40));
    }

    GitHubApi mock(JsonNode... responses) {
        var queue = new ArrayDeque<>(List.of(responses));
        return new GitHubApi((path,token)->{
            assertTrue(path.startsWith("test/project/"));
            assertEquals("test_token",token);
            if(path.contains("check-runs")) assertTrue(path.contains(sha));
            return queue.remove();
        });
    }

    @Test void requiresExplicitGitHubStateAndMatchingNumber() {
        var row = ((com.fasterxml.jackson.databind.node.ObjectNode)meta.deepCopy()).put("number",7).put("state","closed");
        var api = mock();
        assertThrows(GitHubApi.Failure.class, () -> api.parseStatus(row,7));
        assertEquals(GitHubApi.Lifecycle.CLOSED, api.parseStatus(row.put("merged",false),7).state());
        assertEquals(GitHubApi.Lifecycle.MERGED, api.parseStatus(row.put("merged",true),7).state());
        assertThrows(GitHubApi.Failure.class, () -> api.parseStatus(row,8));
        row.put("state","open");
        assertThrows(GitHubApi.Failure.class, () -> api.parseStatus(row,7));
        assertEquals(GitHubApi.Lifecycle.OPEN, api.parseStatus(row.put("merged",false),7).state());
        row.remove("base");
        assertThrows(GitHubApi.Failure.class, () -> api.parseStatus(row,7));
    }

    @Test void importsRenameAndChecks() {
        var checks = mapper.createObjectNode().put("total_count",4);
        var runs = checks.putArray("check_runs");
        for(int i=1;i<=4;i++) runs.addObject().put("name",i<=2?"lint":i==3?"test":"deploy")
                .put("head_sha",sha).put("id",i).put("status","completed")
                .put("conclusion",i==4?"skipped":"success");
        var pr = mock(meta,files,checks,meta).load(request);
        assertEquals("b".repeat(40), pr.github().baseSha());
        assertEquals(List.of("new.js","old.js"),pr.files());
        assertEquals(List.of("deploy","lint"),pr.github().unresolved());
        assertEquals(Evidence.Outcome.PASSED,pr.ci().get("test").outcome());
        assertEquals(Evidence.State.UNAVAILABLE,Evidence.evaluate(List.of(
            new Evidence.Rule("old.js",Evidence.Source.CI,"lint")),pr).getFirst().state());
    }

    @Test void paginatesFilesAndRejectsIncompleteChecks() {
        var page = mapper.createArrayNode();
        for(int i=0;i<100;i++) page.addObject().put("filename","f"+i);
        ((com.fasterxml.jackson.databind.node.ObjectNode)meta).put("changed_files",101);
        var pr = mock(meta,page,files,mapper.createObjectNode(),meta).load(request);
        assertEquals(102,pr.files().size());
        assertNull(pr.ci());
    }

    @Test void rejectsChangedCommitAndIncompleteFiles() {
        var changed = meta.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)((JsonNode)changed).get("head")).put("sha","c".repeat(40));
        assertEquals(409,assertThrows(GitHubApi.Failure.class,()->
            mock(meta,files,mapper.createObjectNode(),(JsonNode)changed).load(request)).status);
        assertEquals(502,assertThrows(GitHubApi.Failure.class,()->
            mock(meta,mapper.createArrayNode()).load(request)).status);
    }

    @Test void rejectsExternalUrlsBeforeSendingToken() {
        for(String link:List.of("https://example.org/o/r/pull/7","https://github.com/o/../pull/4",
                "https://github.com/o/r/pull/9999999999"))
            assertEquals(400,assertThrows(GitHubApi.Failure.class,()->
                mock().load(new GitHubApi.Request(link,"private"))).status);
    }

    @Test void listsOpenPullsAndValidatesPaths() throws Exception {
        var rows = mapper.readTree("""
                [{"number":17,"title":"Update","user":{"login":"ana"},"head":{"ref":"fix"},
                  "draft":true,"updated_at":"2026-01-01T00:00:00Z"}]
                """);
        var api = new GitHubApi((path, token) -> {
            assertEquals("test/project/pulls?state=open&sort=updated&direction=desc&per_page=10&page=2",path);
            return rows;
        });
        var item = api.pulls(new GitHubApi.Browse("test/project",2,null)).getFirst();
        assertEquals("ana",item.author());
        assertEquals("fix",item.branch());
        assertTrue(item.draft());
        assertThrows(GitHubApi.Failure.class,()->api.pulls(new GitHubApi.Browse("test/..",1,null)));
        assertThrows(GitHubApi.Failure.class,()->api.pulls(new GitHubApi.Browse("test/project",0,null)));
    }
}

package dev.releaseboard;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import org.springframework.test.context.TestPropertySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;


import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=${RB_TEST_DB_URL:jdbc:h2:mem:integration}",
        "spring.flyway.placeholders.jsonType=${RB_TEST_JSON_TYPE:json}"
})
class RepositoryApiTest {
    @Autowired MockMvc http;
    @MockitoBean GitHubApi github;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;

    @Test @WithMockUser("versioned")
    void preservesTheFullConfigurationAndRejectsStaleDrafts() throws Exception {
        String repo = "/api/repositories/" + UUID.randomUUID();
        String rules = Files.readString(Path.of("examples/rules.json")).trim().replace("]", """
                ,{"pattern":"docs/**","source":"CI","check":"docs"}]
                """);
        String pr = Files.readString(Path.of("examples/pr.json"));
        String preview = "{\"rules\":" + rules + ",\"pr\":" + pr + "}";
        http.perform(put(repo).param("expectedVersion","0").param("github","org/old")
                .with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent()).andExpect(header().string("X-Rule-Version","1"));
        http.perform(put(repo).param("expectedVersion","1").with(csrf()).contentType("application/json").content(rules))
                .andExpect(header().string("X-Rule-Version","1"));
        http.perform(post(repo+"/preview?expectedVersion=1").with(csrf()).contentType("application/json").content(preview))
                .andExpect(status().isOk());
        var saved = http.perform(post(repo+"/evaluations?expectedVersion=1")
                .with(csrf()).contentType("application/json").content(pr))
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.findings.length()").value(2))
                .andReturn().getResponse().getContentAsByteArray();
        long id = mapper.readTree(saved).get("id").asLong();
        String changed = rules.replace("guest-login","new-test");
        http.perform(put(repo).with(csrf()).contentType("application/json").content(changed))
                .andExpect(status().is(428));
        http.perform(put(repo+"?expectedVersion=1").with(csrf()).contentType("application/json").content(changed))
                .andExpect(header().string("X-Rule-Version","2"));
        http.perform(put(repo+"?expectedVersion=2&github=org/new").with(csrf()).contentType("application/json").content(changed))
                .andExpect(header().string("X-Rule-Version","3"));
        http.perform(put(repo+"?expectedVersion=1").with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RULE_VERSION_CONFLICT"));
        http.perform(post(repo+"/preview?expectedVersion=1").with(csrf()).contentType("application/json").content(preview))
                .andExpect(status().isConflict());
        http.perform(post(repo+"/preview?expectedVersion=3").with(csrf()).contentType("application/json").content(preview))
                .andExpect(status().isConflict());
        http.perform(post(repo+"/evaluations?expectedVersion=1").with(csrf()).contentType("application/json").content(pr))
                .andExpect(status().isConflict());
        http.perform(get(repo+"/versions").with(user("other"))).andExpect(status().isNotFound());
        http.perform(get(repo+"/versions")).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].version").value(3)).andExpect(jsonPath("$[0].github").value("org/new"))
                .andExpect(jsonPath("$[1].author").value("versioned")).andExpect(jsonPath("$[1].recordedAt").isNotEmpty())
                .andExpect(jsonPath("$[1].github").value("org/old")).andExpect(jsonPath("$[1].rules[1].check").value("new-test"));
        http.perform(get("/api/history/"+id)).andExpect(jsonPath("$.ruleVersion.version").value(1))
                .andExpect(jsonPath("$.ruleVersion.github").value("org/old"))
                .andExpect(jsonPath("$.ruleVersion.rules[1].check").value("guest-login"))
                .andExpect(jsonPath("$.ruleVersion.rules[2].check").value("docs"));
        http.perform(get("/api/history")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void onlyOneConcurrentWriterCanPublishTheNextVersion() throws Exception {
        String repo = "/api/repositories/" + UUID.randomUUID();
        String rules = Files.readString(Path.of("examples/rules.json"));
        var owner = user("concurrent");
        http.perform(put(repo).with(owner).with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var writes = java.util.List.of("first","second").stream().map(check -> pool.submit(() -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return http.perform(put(repo+"?expectedVersion=1").with(user("concurrent")).with(csrf())
                        .contentType("application/json").content(rules.replace("guest-login",check)))
                        .andReturn().getResponse().getStatus();
            })).toList();
            var results = new java.util.ArrayList<Integer>();
            for (var write : writes) results.add(write.get(10, java.util.concurrent.TimeUnit.SECONDS));
            results.sort(Integer::compareTo);
            org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(204,409), results);
        }
        http.perform(get(repo+"/versions").with(owner)).andExpect(jsonPath("$.length()").value(2));
    }

    @Test @WithMockUser("duringImport")
    void rejectsChangesEvenIfTheSameRulesReturnDuringGitHubRead() throws Exception {
        String repo = "/api/repositories/" + UUID.randomUUID();
        String rules = Files.readString(Path.of("examples/rules.json"));
        http.perform(put(repo).with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        when(github.read("https://github.com/org/project/pull/42","duringImport")).thenAnswer(invocation -> {
            http.perform(put(repo+"?expectedVersion=1").with(user("duringImport")).with(csrf())
                    .contentType("application/json").content(rules.replace("guest-login","login")))
                    .andExpect(status().isNoContent());
            http.perform(put(repo+"?expectedVersion=2").with(user("duringImport")).with(csrf())
                    .contentType("application/json").content(rules)).andExpect(status().isNoContent());
            return mapper.readValue(imported, Evidence.PullRequest.class);
        });
        http.perform(post(repo+"/evaluations?expectedVersion=1").with(csrf()).contentType("application/json").content(imported))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RULE_VERSION_CONFLICT"));
        http.perform(get("/api/history").with(user("duringImport"))).andExpect(jsonPath("$.length()").value(0));
    }

    @Test @WithMockUser("monitor")
    @org.springframework.transaction.annotation.Transactional
    void monitorsOnlyOwnedProjectsAndKeepsHistoryIntact() throws Exception {
        String repo = "/api/repositories/app";
        String rules = Files.readString(Path.of("examples/rules.json"));
        http.perform(put(repo).param("github","org/project").with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        String path = "/api/github/monitor";
        String body = """
                {"name":"app","project":"org/project","page":1}
                """;
        http.perform(post(path).contentType("application/json").content(body)).andExpect(status().isForbidden());
        http.perform(post(path).with(user("other")).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isNotFound());
        http.perform(post(path).with(csrf()).contentType("application/json").content(body.replace("org/project","other/app")))
                .andExpect(status().isConflict());
        verifyNoInteractions(github);
        var pr = mapper.readValue(imported, Evidence.PullRequest.class);
        when(github.read("https://github.com/org/project/pull/42","monitor")).thenReturn(pr);
        for (int i=0; i<2; i++)
            http.perform(post(repo+"/evaluations").with(csrf()).contentType("application/json").content(imported))
                    .andExpect(status().isOk());
        http.perform(get("/api/pull-requests").with(user("other"))).andExpect(jsonPath("$.length()").value(0));
        http.perform(get("/api/pull-requests")).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].rulesChanged").value(false))
                .andExpect(jsonPath("$[0].results[1].state").value("NOT_APPLICABLE"));
        var origin = pr.github();
        var same = new GitHubApi.Item(42,"Title","dev","fix",false,"","main",origin.sha(),origin.baseSha());
        var changed = new GitHubApi.Item(42,"Title","dev","fix",false,"","main","c".repeat(40),origin.baseSha());
        var base = new GitHubApi.Item(42,"Title","dev","fix",false,"","main",origin.sha(),"d".repeat(40));
        when(github.browse("org/project",1,"monitor")).thenReturn(java.util.List.of(changed))
                .thenReturn(java.util.List.of(base)).thenReturn(java.util.List.of(same));
        when(github.refreshChecks(pr,"monitor")).thenReturn(mapper.readValue(imported.replace("PASSED","FAILED"), Evidence.PullRequest.class))
                .thenThrow(new GitHubApi.Failure(429,"Limite"));
        for (String reason : java.util.List.of("HEAD","BASE","CI","UNAVAILABLE"))
            http.perform(post(path).with(csrf()).contentType("application/json").content(body))
                    .andExpect(jsonPath("$[0].change").value(reason));
        http.perform(put(repo).param("expectedVersion","1").with(csrf()).contentType("application/json").content(rules.replace("guest-login","login")))
                .andExpect(status().isNoContent());
        http.perform(get("/api/pull-requests")).andExpect(jsonPath("$[0].rulesChanged").value(true));
        http.perform(get("/api/history")).andExpect(jsonPath("$.length()").value(2));
    }

    @Test @WithMockUser("lifecycle")
    @org.springframework.transaction.annotation.Transactional
    void archivesConfirmedClosuresAndRestoresReopenedPulls() throws Exception {
        String repo = "/api/repositories/app";
        String rules = Files.readString(Path.of("examples/rules.json"));
        http.perform(put(repo).param("github","org/project").with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        var content = imported.replace("\"src/auth/a\"", "\"src/auth/a\",\"docs/guide.md\"");
        var pr = mapper.readValue(content, Evidence.PullRequest.class);
        when(github.read("https://github.com/org/project/pull/42","lifecycle")).thenReturn(pr);
        http.perform(post(repo+"/evaluations").with(csrf()).contentType("application/json").content(content))
                .andExpect(status().isOk());
        var latest = http.perform(get("/api/pull-requests")).andExpect(jsonPath("$[0].uncovered").value(1))
                .andReturn().getResponse().getContentAsByteArray();
        long id = mapper.readTree(latest).get(0).get("id").asLong();
        String path = "/api/github/monitor/" + id;
        http.perform(post(path)).andExpect(status().isForbidden());
        http.perform(post(path).with(user("other")).with(csrf())).andExpect(status().isNotFound());
        verify(github,never()).status(anyString(),anyInt(),anyString());
        var pull = new GitHubApi.Item(42,"Title","dev","fix",false,"","main",pr.github().sha(),pr.github().baseSha());
        when(github.status("org/project",42,"lifecycle"))
                .thenThrow(new GitHubApi.Failure(404,"Sem acesso"))
                .thenReturn(new GitHubApi.PullStatus(pull, GitHubApi.Lifecycle.CLOSED))
                .thenThrow(new GitHubApi.Failure(429,"Limite"))
                .thenReturn(new GitHubApi.PullStatus(pull, GitHubApi.Lifecycle.MERGED));
        http.perform(post(path).with(csrf())).andExpect(status().isNotFound());
        http.perform(get("/api/pull-requests")).andExpect(jsonPath("$[0].githubState").doesNotExist());
        http.perform(post(path).with(csrf())).andExpect(jsonPath("$.state").value("CLOSED"));
        http.perform(post(path).with(csrf())).andExpect(status().isTooManyRequests());
        http.perform(get("/api/pull-requests")).andExpect(jsonPath("$[0].githubState").value("CLOSED"))
                .andExpect(jsonPath("$[0].githubCheckedAt").isNotEmpty());
        verify(github,never()).refreshChecks(any(),anyString());
        when(github.browse("org/project",1,"lifecycle")).thenReturn(java.util.List.of(pull));
        when(github.refreshChecks(pr,"lifecycle")).thenReturn(pr);
        http.perform(post("/api/github/monitor").with(csrf()).contentType("application/json").content("""
                {"name":"app","project":"org/project","page":1}
                """)).andExpect(jsonPath("$[0].state").value("OPEN"));
        http.perform(get("/api/pull-requests")).andExpect(jsonPath("$[0].githubState").value("OPEN"));
        http.perform(post(path).with(csrf())).andExpect(jsonPath("$.state").value("MERGED"));
        http.perform(get("/api/pull-requests")).andExpect(jsonPath("$[0].githubState").value("MERGED"));
        http.perform(get("/api/history")).andExpect(jsonPath("$.length()").value(1));
        http.perform(get("/api/history/"+id)).andExpect(jsonPath("$.pr.github.title").value("Título antigo"));
        http.perform(put(repo).param("expectedVersion","1").param("github","org/other").with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        http.perform(post(path).with(csrf())).andExpect(status().isConflict());
        verify(github,times(4)).status(anyString(),anyInt(),anyString());
    }

    private final String imported = """
            {"number":42,"files":["src/auth/a"],
             "ci":{"auth":{"outcome":"PASSED","reference":"https://github.com/org/project/runs/35"}},
             "manual":{"guest-login":{"outcome":"NOT_APPLICABLE","reference":"Documentação interna"}},
             "note":"Revisado","github":{"repository":"org/project","title":"Título antigo","unresolved":[],
             "sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","baseSha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}}
            """;

    @Test @WithMockUser("auditor")
    @org.springframework.transaction.annotation.Transactional
    void verifiesGitHubBeforeSavingAndRetainsOnlyLocalManualData() throws Exception {
        String repo = "/api/repositories/audit";
        String rules = Files.readString(Path.of("examples/rules.json"));
        http.perform(put(repo).with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        http.perform(post(repo + "/preview").with(csrf()).contentType("application/json")
                .content("{\"rules\":" + rules + ",\"pr\":" + imported + "}"))
                .andExpect(jsonPath("$.findings[1].state").value("NOT_APPLICABLE"));
        verifyNoInteractions(github);
        var remote = mapper.readValue(imported.replace("Título antigo","Atualizado")
                .replace("Revisado","Ignorar").replace("Documentação interna","Ignorar"), Evidence.PullRequest.class);
        when(github.read("https://github.com/org/project/pull/42", "auditor")).thenReturn(remote);
        var response = http.perform(post(repo + "/evaluations").with(csrf()).contentType("application/json")
                .content(imported)).andExpect(status().isOk()).andReturn();
        long id = mapper.readTree(response.getResponse().getContentAsByteArray()).get("id").asLong();
        http.perform(get("/api/history/" + id))
                .andExpect(jsonPath("$.githubVerified").value(true))
                .andExpect(jsonPath("$.pr.github.title").value("Atualizado"))
                .andExpect(jsonPath("$.pr.note").value("Revisado"))
                .andExpect(jsonPath("$.report.findings[1].evidence.reference").value("Documentação interna"));
        http.perform(get("/api/history"))
                .andExpect(jsonPath("$[0].checks").value(2))
                .andExpect(jsonPath("$[0].pending").value(0))
                .andExpect(jsonPath("$[0].exempted").value(1));
        http.perform(get("/api/history/" + id).with(user("other"))).andExpect(status().isNotFound());
    }

    @Test @WithMockUser("reviewer")
    @org.springframework.transaction.annotation.Transactional
    void rejectsStaleOrAlteredImportsWithoutWritingHistory() throws Exception {
        String repo = "/api/repositories/changes";
        http.perform(put(repo).with(csrf()).contentType("application/json")
                .content(Files.readString(Path.of("examples/rules.json")))).andExpect(status().isNoContent());
        String url = repo + "/evaluations";
        String link = "https://github.com/org/project/pull/42";
        when(github.read(link,"reviewer")).thenReturn(mapper.readValue(imported, Evidence.PullRequest.class));
        for (String changed : java.util.List.of(
                imported.replace("a".repeat(40),"c".repeat(40)),
                imported.replace("b".repeat(40),"d".repeat(40)),
                imported.replace("\"" + "b".repeat(40) + "\"", "null"),
                imported.replace("src/auth/a","README.md"),
                imported.replace("PASSED","FAILED"),
                imported.replace("/runs/35","/runs/90"),
                imported.replace("[]","[\"auth\"]"))) {
            http.perform(post(url).with(csrf()).contentType("application/json").content(changed))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.message").exists());
        }
        http.perform(post(url).with(csrf()).contentType("application/json")
                .content(imported.replace("PASSED","NOT_APPLICABLE"))).andExpect(status().isBadRequest());
        when(github.read(link,"reviewer")).thenThrow(new GitHubApi.Failure(502,"GitHub indisponível"));
        http.perform(post(url).with(csrf()).contentType("application/json").content(imported))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.message").value("GitHub indisponível"));
        http.perform(get("/api/history")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void readsSnapshotsCreatedBeforeVerification() throws Exception {
        var snapshot = mapper.readValue("""
                {"pr":{"number":7,"files":["README.md"],"github":{"repository":"org/project","title":"Docs",
                "sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","unresolved":[]}},
                "report":{"repository":"docs","number":7,"findings":[]}}
                """, Evaluation.Snapshot.class);
        org.junit.jupiter.api.Assertions.assertFalse(snapshot.githubVerified());
        org.junit.jupiter.api.Assertions.assertNull(snapshot.pr().github().baseSha());
    }

    @Test @WithMockUser("updated")
    @org.springframework.transaction.annotation.Transactional
    void recordsNewReviewWithoutRewritingExemptions() throws Exception {
        String repo = "/api/repositories/renew";
        String rules = Files.readString(Path.of("examples/rules.json"));
        http.perform(put(repo).with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        String manual = """
                {"number":42,"files":["src/auth/a"],"ci":{},
                 "manual":{"guest-login":{"outcome":"NOT_APPLICABLE","reference":"Somente documentação"}}}
                """;
        for (String pr : java.util.List.of(manual, manual.replace("NOT_APPLICABLE", "PASSED")
                .replace("Somente documentação", "Teste executado"))) {
            http.perform(post(repo + "/evaluations").with(csrf()).contentType("application/json").content(pr))
                    .andExpect(status().isOk());
        }
        var response = http.perform(get("/api/history"))
                .andExpect(jsonPath("$[0].exempted").value(0))
                .andExpect(jsonPath("$[0].pending").value(1))
                .andExpect(jsonPath("$[1].exempted").value(1))
                .andExpect(jsonPath("$[1].pending").value(1)).andReturn();
        var latest = mapper.readTree(response.getResponse().getContentAsByteArray()).get(0).get("id");
        http.perform(get("/api/history/" + latest))
                .andExpect(jsonPath("$.githubVerified").value(false))
                .andExpect(jsonPath("$.report.findings[1].state").value("PASSED"))
                .andExpect(jsonPath("$.previous.findings[1].state").value("NOT_APPLICABLE"))
                .andExpect(jsonPath("$.previous.findings[1].evidence.reference").value("Somente documentação"));
        verifyNoInteractions(github);
    }

    @Test void protectsApi() throws Exception {
        http.perform(post("/api/github/pulls").with(csrf())).andExpect(status().isUnauthorized());
        http.perform(get("/api/repositories/demo")).andExpect(status().isUnauthorized());
        http.perform(post("/api/register")).andExpect(status().isForbidden());
    }

    @Test @WithMockUser("linked")
    @org.springframework.transaction.annotation.Transactional
    void linkedRepository() throws Exception {
        String repo = "/api/repositories/docs";
        String rules = Files.readString(Path.of("examples/rules.json"));
        http.perform(put(repo).param("github","org/..").with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isBadRequest());
        for(String url : java.util.List.of(repo+"?github=github/docs",repo)) {
            http.perform(put(url).with(csrf()).contentType("application/json").content(rules))
                    .andExpect(status().isNoContent());
        }
        http.perform(get("/api/repositories")).andExpect(jsonPath("$[0].github").value("github/docs"));
        String pr = """
                {"number":1,"files":["README.md"],"github":{"repository":"other/docs","title":"Test",
                "sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","unresolved":[]}}
                """;
        http.perform(post(repo+"/evaluations").with(csrf()).contentType("application/json").content(pr))
                .andExpect(status().isConflict());
        http.perform(put(repo).param("expectedVersion","1").param("github","").with(csrf()).contentType("application/json").content(rules))
                .andExpect(status().isNoContent());
        http.perform(get("/api/repositories")).andExpect(jsonPath("$[0].github").doesNotExist());
    }

    @Test void registersLogsInAndLogsOut() throws Exception {
        String username = "test" + UUID.randomUUID().toString().substring(0,12);
        String password = UUID.randomUUID().toString();
        http.perform(post("/api/register").with(csrf()).param("username", username).param("password", password))
                .andExpect(status().isNoContent());
        http.perform(post("/api/login").with(csrf()).param("username", username).param("password", "wrong"))
                .andExpect(status().isUnauthorized());
        var login = http.perform(post("/api/login").with(csrf()).param("username", username).param("password", password))
                .andExpect(status().isNoContent()).andReturn();
        var session = (org.springframework.mock.web.MockHttpSession) login.getRequest().getSession(false);
        http.perform(get("/api/session").session(session)).andExpect(jsonPath("$.username").value(username));
        http.perform(post("/api/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
    }

    @WithMockUser
    @org.springframework.transaction.annotation.Transactional
    @Test void evaluatesSavedRules() throws Exception {
        String repo = "/api/repositories/" + UUID.randomUUID();
        String url = repo + "/evaluations";
        String pr = Files.readString(Path.of("examples/pr.json"));
        String rules = Files.readString(Path.of("examples/rules.json"));
        String preview = "{\"rules\":" + rules + ",\"pr\":" + pr + "}";
        http.perform(post(repo + "/preview").with(csrf()).contentType("application/json").content(preview))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.findings[1].state").value("MISSING"));
        http.perform(get(repo)).andExpect(status().isNotFound());
        http.perform(get("/api/history")).andExpect(jsonPath("$.length()").value(0));
        http.perform(post(repo + "/preview").with(csrf()).contentType("application/json")
                .content(preview.replace(rules, "[]"))).andExpect(status().isBadRequest());
        http.perform(post(url).with(csrf()).contentType("application/json").content(pr))
                .andExpect(status().isNotFound());
        http.perform(put(repo).with(csrf()).contentType("application/json")
                .content(rules))
                .andExpect(status().isNoContent());
        http.perform(get(repo).with(user("other"))).andExpect(status().isNotFound());
        http.perform(get("/api/repositories").with(user("other"))).andExpect(jsonPath("$.length()").value(0));
        http.perform(get("/api/repositories")).andExpect(jsonPath("$[0].rules[0].check").value("auth"));
        http.perform(get(repo)).andExpect(status().isOk()).andExpect(content().json(rules));
        http.perform(post(url).with(csrf()).contentType("application/json").content(pr))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.findings[0].state").value("PASSED"))
                .andExpect(jsonPath("$.findings[1].state").value("MISSING"));
        http.perform(post(url).with(csrf()).contentType("application/json")
                .content(pr.replace("PASSED", "FAILED").replace("\"manual\":{}", "\"manual\":null, \"note\":\"Reteste\"")))
                .andExpect(jsonPath("$.findings[0].state").value("FAILED"))
                .andExpect(jsonPath("$.findings[1].state").value("UNAVAILABLE"));
        var history = http.perform(get("/api/history"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].pending").value(2))
                .andExpect(jsonPath("$[1].pending").value(1)).andReturn();
        var entries = new com.fasterxml.jackson.databind.ObjectMapper().readTree(history.getResponse().getContentAsString());
        var id = entries.get(1).get("id").asLong();
        http.perform(get("/api/history/" + entries.get(0).get("id").asLong()))
                .andExpect(jsonPath("$.pr.note").value("Reteste"))
                .andExpect(jsonPath("$.author").value("user"))
                .andExpect(jsonPath("$.previous.id").value((int)id))
                .andExpect(jsonPath("$.previous.findings[0].state").value("PASSED"));
        http.perform(get("/api/history/" + id))
                .andExpect(jsonPath("$.previous").doesNotExist())
                .andExpect(jsonPath("$.report.findings[0].state").value("PASSED"))
                .andExpect(jsonPath("$.pr.number").value(42));
        http.perform(get("/api/history/" + id).with(user("other"))).andExpect(status().isNotFound());
        http.perform(get("/api/history").with(user("other"))).andExpect(jsonPath("$.length()").value(0));
        http.perform(put(repo).with(csrf()).contentType("application/json").content("[{}]"))
                .andExpect(status().isBadRequest());
    }
}

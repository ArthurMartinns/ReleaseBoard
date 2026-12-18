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
        http.perform(put(repo).param("github","").with(csrf()).contentType("application/json").content(rules))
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

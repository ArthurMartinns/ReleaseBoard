package dev.releaseboard;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;


import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RB_TEST_DB", matches = "true")
class RepositoryApiTest {
    @Autowired MockMvc http;

    @Test void evaluatesSavedRules() throws Exception {
        String repo = "/api/repositories/" + UUID.randomUUID();
        String url = repo + "/evaluations";
        String pr = Files.readString(Path.of("examples/pr.json"));
        http.perform(post(url).contentType("application/json").content(pr))
                .andExpect(status().isNotFound());
        http.perform(put(repo).contentType("application/json")
                .content(Files.readString(Path.of("examples/rules.json"))))
                .andExpect(status().isNoContent());
        http.perform(post(url).contentType("application/json").content(pr))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.findings[0].state").value("PASSED"))
                .andExpect(jsonPath("$.findings[1].state").value("MISSING"));
        http.perform(post(url).contentType("application/json")
                .content(pr.replace("PASSED", "FAILED").replace("\"manual\":{}", "\"manual\":null")))
                .andExpect(jsonPath("$.findings[0].state").value("FAILED"))
                .andExpect(jsonPath("$.findings[1].state").value("UNAVAILABLE"));
        http.perform(put(repo).contentType("application/json").content("[{}]"))
                .andExpect(status().isBadRequest());
    }
}

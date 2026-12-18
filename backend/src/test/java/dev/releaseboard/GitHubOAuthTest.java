package dev.releaseboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:oauth","spring.flyway.placeholders.jsonType=json"})
@AutoConfigureMockMvc
class GitHubOAuthTest {
    @Autowired MockMvc http;
    @Autowired GitHubTokens tokens;
    @Autowired JdbcTemplate db;
    @MockitoBean GitHubProvider provider;
    @MockitoBean AppCredentials credentials;
    private final Properties app=new Properties();
    private final String path="/api/github/oauth";

    @BeforeEach void setup() {
        app.setProperty("client","demo-client");
        app.setProperty("key",Base64.getEncoder().encodeToString(new byte[32]));
        when(credentials.read()).thenReturn(app);
        when(credentials.require()).thenReturn(app);
        when(credentials.ready(app)).thenReturn(true);
    }

    @Test void checksStateRotatesTokensAndDisconnects() throws Exception {
        db.update("insert into local_account(id,username,password_hash) values(101,'alice','unused')");
        var session=new MockHttpSession();
        http.perform(post(path).session(session).with(user("alice")).with(csrf())
                .contentType("application/json").content("{\"origin\":\"http://127.0.0.1:5173\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.containsString("code_challenge_method=S256")));
        var flow=(GitHubOAuth.Flow)session.getAttribute("githubFlow");
        http.perform(get(path+"/callback").session(session).with(user("alice")).param("state","incorrect"))
                .andExpect(status().isBadRequest());
        http.perform(get(path+"/callback").session(session).with(user("bob")).param("state",flow.state()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(provider);
        var mapper=new ObjectMapper();
        when(provider.exchange(eq(app),anyMap())).thenReturn(
                mapper.readTree("{\"access_token\":\"original-value\",\"refresh_token\":\"refresh-value\",\"expires_in\":20}"),
                mapper.readTree("{\"access_token\":\"rotated-value\",\"refresh_token\":\"refresh-next\",\"expires_in\":3600}"));
        when(provider.login("original-value")).thenReturn("octo");
        http.perform(get(path+"/callback").session(session).with(user("alice")).param("state",flow.state()).param("code","first"))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl("http://127.0.0.1:5173/?github=connected"));
        http.perform(get(path+"/callback").session(session).with(user("alice")).param("state",flow.state()).param("code","first"))
                .andExpect(status().isBadRequest());
        verify(provider).exchange(app,Map.of("code","first","code_verifier",flow.verifier(),"redirect_uri",flow.callback()));
        String encrypted=db.queryForObject("select credentials from rb_github_connection where username='alice'",String.class);
        assertFalse(encrypted.contains("original-value"));
        assertFalse(encrypted.contains("refresh-value"));
        assertEquals("",tokens.access("bob"));
        assertEquals("rotated-value",tokens.access("alice"));
        assertEquals("rotated-value",tokens.access("alice"));
        verify(provider,times(1)).exchange(app,Map.of("grant_type","refresh_token","refresh_token","refresh-value"));
        http.perform(get(path).with(user("alice"))).andExpect(jsonPath("$.login").value("octo"));
        http.perform(delete(path).with(user("alice"))).andExpect(status().isForbidden());
        http.perform(delete(path).with(user("alice")).with(csrf())).andExpect(status().isNoContent());
        assertEquals("",tokens.access("alice"));
    }

    @Test void rejectsUntrustedReturnAddress() throws Exception {
        http.perform(post(path).with(user("bob")).with(csrf())
                .contentType("application/json").content("{\"origin\":\"https://example.org\"}"))
                .andExpect(status().isBadRequest());
        http.perform(get(path)).andExpect(status().isUnauthorized());
    }
}

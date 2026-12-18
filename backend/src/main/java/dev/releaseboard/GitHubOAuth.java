package dev.releaseboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.time.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
class AppCredentials {
    Properties read() {
        var p = new Properties();
        Path file = Path.of("data/github.properties");
        if (Files.exists(file)) {
            try (var in = Files.newInputStream(file)) { p.load(in); }
            catch (IOException ex) { throw new GitHubApi.Failure(503,"Configuração GitHub inacessível."); }
        }
        for (var name : List.of("client","secret","slug","key")) {
            var env = System.getenv("RB_GITHUB_" + name.toUpperCase(Locale.ROOT));
            if (env != null) p.setProperty(name,env);
        }
        return p;
    }

    boolean ready(Properties p) {
        return List.of("client","secret","slug","key").stream().allMatch(k -> !p.getProperty(k,"").isBlank());
    }

    Properties require() {
        var p = read();
        if (!ready(p)) throw new GitHubApi.Failure(503,"Configure a GitHub App neste servidor.");
        return p;
    }
}

@Component
class GitHubProvider {
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    GitHubProvider(ObjectMapper mapper) { this.mapper=mapper; }

    static String form(Map<String,String> fields) {
        var params = new StringJoiner("&");
        fields.forEach((k,v)->params.add(k+"="+URLEncoder.encode(v,UTF_8)));
        return params.toString();
    }

    JsonNode exchange(Properties app, Map<String,String> fields) {
        var data = new HashMap<>(fields);
        data.put("client_id",app.getProperty("client"));
        data.put("client_secret",app.getProperty("secret"));
        var json = send(HttpRequest.newBuilder(URI.create("https://github.com/login/oauth/access_token"))
                .header("Content-Type","application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(data))));
        if (json.path("access_token").asText("").isBlank()) throw reconnect();
        return json;
    }

    String login(String token) {
        String login=send(HttpRequest.newBuilder(URI.create("https://api.github.com/user"))
                .header("Authorization","Bearer "+token)).path("login").asText("");
        if(login.isBlank()) throw reconnect();
        return login;
    }

    private JsonNode send(HttpRequest.Builder builder) {
        try {
            var req = builder.timeout(Duration.ofSeconds(15)).header("Accept","application/json")
                    .header("User-Agent","ReleaseBoard").build();
            var result = http.send(req,HttpResponse.BodyHandlers.ofByteArray());
            if(result.statusCode()==401) throw reconnect();
            if(result.statusCode()==200) return mapper.readTree(result.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {}
        throw new GitHubApi.Failure(502,"GitHub indisponível. Tente novamente.");
    }

    static GitHubApi.Failure reconnect() {
        return new GitHubApi.Failure(422,"Autorização inválida ou expirada. Reconecte o GitHub.");
    }
}

@Component
class GitHubTokens {
    private final AppCredentials config;
    private final GitHubProvider provider;
    private final JdbcTemplate db;
    private static final SecureRandom RANDOM = new SecureRandom();
    GitHubTokens(AppCredentials config, GitHubProvider provider, JdbcTemplate db) {
        this.config=config;
        this.provider=provider;
        this.db=db;
    }

    static String random() {
        byte[] bytes=new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String crypt(Properties app, String user, String value, boolean encrypt) {
        try {
            byte[] key=Base64.getDecoder().decode(app.getProperty("key"));
            if(key.length!=32) throw new GeneralSecurityException();
            byte[] data=encrypt ? value.getBytes(UTF_8) : Base64.getDecoder().decode(value);
            byte[] nonce=encrypt ? new byte[12] : Arrays.copyOf(data,12);
            if(encrypt) RANDOM.nextBytes(nonce);
            var cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD((app.getProperty("client")+":"+user).getBytes(UTF_8));
            if(!encrypt) return new String(cipher.doFinal(data,12,data.length-12),UTF_8);
            var out=new ByteArrayOutputStream();
            out.writeBytes(nonce);
            out.writeBytes(cipher.doFinal(data));
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch(GeneralSecurityException | IllegalArgumentException ex) {
            throw GitHubProvider.reconnect();
        }
    }

    private record Saved(String credentials,long expires) {}

    private void store(String user, Properties app, JsonNode result, String login) {
        long ttl=result.path("expires_in").asLong(0);
        long expires=ttl>0 ? Instant.now().getEpochSecond()+ttl : Long.MAX_VALUE;
        String pair=result.path("access_token").asText()+"\n"+result.path("refresh_token").asText("");
        var encrypted=crypt(app,user,pair,true);
        if(login!=null) {
            db.update("delete from rb_github_connection where username=?",user);
            db.update("insert into rb_github_connection(username,github_login,credentials,expires_at) values(?,?,?,?)",
                    user,login,encrypted,expires);
        } else {
            db.update("update rb_github_connection set credentials=?,expires_at=? where username=?",encrypted,expires,user);
        }
    }

    @Transactional
    public void connect(String user,String code,String verifier,String redirect) {
        var app=config.require();
        var result=provider.exchange(app,Map.of("code",code,"code_verifier",verifier,"redirect_uri",redirect));
        store(user,app,result,provider.login(result.get("access_token").asText()));
    }

    @Transactional
    public String access(String user) {
        var rows=db.query("select credentials,expires_at from rb_github_connection where username=? for update",
                (rs,i)->new Saved(rs.getString(1),rs.getLong(2)),user);
        if(rows.isEmpty()) return "";
        var app=config.require();
        var saved=rows.getFirst();
        var pair=crypt(app,user,saved.credentials(),false).split("\n",-1);
        if(saved.expires()>Instant.now().getEpochSecond()+90) return pair[0];
        if(pair[1].isBlank()) throw GitHubProvider.reconnect();
        var result=provider.exchange(app,Map.of("grant_type","refresh_token","refresh_token",pair[1]));
        store(user,app,result,null);
        return result.get("access_token").asText();
    }

    String login(String user) {
        return db.query("select github_login from rb_github_connection where username=?",
                (rs,i)->rs.getString(1),user).stream().findFirst().orElse("");
    }

    void disconnect(String user) {
        db.update("delete from rb_github_connection where username=?",user);
    }
}

@RestController
@RequestMapping("/api/github/oauth")
class GitHubOAuth {
    private final AppCredentials config;
    private final GitHubTokens tokens;
    GitHubOAuth(AppCredentials config, GitHubTokens tokens) { this.config=config; this.tokens=tokens; }

    record Flow(String user,String state,String verifier,String callback,String origin,long deadline) {}
    record Start(String origin) {}

    @GetMapping
    Map<String,Object> status(Principal user) {
        var app=config.read();
        return Map.of("configured",config.ready(app),"login",tokens.login(user.getName()),
                "slug",app.getProperty("slug",""));
    }

    @PostMapping
    ResponseEntity<?> begin(Principal user,HttpSession session,@RequestBody Start start) throws NoSuchAlgorithmException {
        var app=config.read();
        if(!config.ready(app)) return ResponseEntity.status(503).build();
        String origin=start.origin();
        if(origin==null || !origin.matches("http://(localhost|127[.]0[.]0[.]1):(5173|8080)"))
            return ResponseEntity.badRequest().build();
        String callback=origin.replace(":5173",":8080")+"/api/github/oauth/callback";
        var flow=new Flow(user.getName(),GitHubTokens.random(),GitHubTokens.random(),callback,origin,
                Instant.now().getEpochSecond()+600);
        session.setAttribute("githubFlow",flow);
        String challenge=Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(flow.verifier().getBytes(UTF_8)));
        return ResponseEntity.ok(Map.of("url","https://github.com/login/oauth/authorize?"+
                GitHubProvider.form(Map.of("client_id",app.getProperty("client"),"state",flow.state(),
                    "redirect_uri",callback,"code_challenge",challenge,"code_challenge_method","S256"))));
    }

    @GetMapping("/callback")
    ResponseEntity<Void> callback(Principal user,HttpSession session,
            @RequestParam(defaultValue="") String state,@RequestParam(defaultValue="") String code) {
        Flow flow;
        synchronized(session) {
            flow=(Flow)session.getAttribute("githubFlow");
            if(flow==null || !flow.user().equals(user.getName()) || !flow.state().equals(state)
                    || flow.deadline()<Instant.now().getEpochSecond()) return ResponseEntity.badRequest().build();
            session.removeAttribute("githubFlow");
        }
        String outcome="cancelled";
        if(!code.isBlank()) {
            try {
                tokens.connect(user.getName(),code,flow.verifier(),flow.callback());
                outcome="connected";
            } catch(GitHubApi.Failure ex) { outcome="failed"; }
        }
        return ResponseEntity.status(303).header("Referrer-Policy","no-referrer")
                .location(URI.create(flow.origin()+"/?github="+outcome)).build();
    }

    @DeleteMapping
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void disconnect(Principal user,HttpSession session) {
        session.removeAttribute("githubFlow");
        tokens.disconnect(user.getName());
    }
}

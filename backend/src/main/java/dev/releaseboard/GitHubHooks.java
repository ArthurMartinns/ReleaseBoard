package dev.releaseboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.bind.annotation.*;

@RestController
@EnableScheduling
class GitHubHooks {
    private final ObjectMapper mapper;
    private final JdbcTemplate db;
    private final String secret;
    final String account, local, project, binding;
    final boolean publish;

    GitHubHooks(ObjectMapper mapper, JdbcTemplate db,
                @Value("${RB_WEBHOOK_SECRET:}") String secret,
                @Value("${RB_ACCOUNT:}") String account,
                @Value("${RB_REPOSITORY:}") String local,
                @Value("${RB_PROJECT:}") String project,
                @Value("${RB_PUBLISH_CHECKS:false}") boolean publish) {
        this.mapper = mapper;
        this.db = db;
        this.secret = secret;
        this.account = account;
        this.local = local;
        this.project = project;
        this.binding = account + ":" + local + ":" + project;
        this.publish = publish;
        if (!secret.isEmpty() && (secret.isBlank() || !GitHubApi.validRepository(project)
                || !account.matches("[a-zA-Z0-9_-]{3,32}") || !local.matches("[a-zA-Z0-9_-]{1,255}")))
            throw new IllegalArgumentException("Confira a configuração do webhook do ReleaseBoard.");
    }

    boolean enabled() { return !secret.isEmpty(); }

    private boolean valid(byte[] body, String signature) throws GeneralSecurityException {
        if (signature == null || !signature.matches("sha256=[a-f0-9]{64}")) return false;
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(signature.substring(7)));
    }

    @PostMapping("/api/github/webhook")
    ResponseEntity<Void> receive(HttpServletRequest request) throws IOException, GeneralSecurityException {
        if (!enabled()) return ResponseEntity.notFound().build();
        int limit = 2 * 1024 * 1024;
        byte[] body = request.getInputStream().readNBytes(limit + 1);
        if (body.length > limit) return ResponseEntity.status(413).build();
        if (!valid(body, request.getHeader("X-Hub-Signature-256"))) return ResponseEntity.status(403).build();
        String delivery = request.getHeader("X-GitHub-Delivery");
        if (delivery == null || !delivery.matches("[a-zA-Z0-9-]{1,64}")) return ResponseEntity.badRequest().build();
        com.fasterxml.jackson.databind.JsonNode data;
        try { data = mapper.readTree(body); }
        catch (IOException malformed) { return ResponseEntity.badRequest().build(); }
        if (!data.isObject()) return ResponseEntity.badRequest().build();
        if (!project.equalsIgnoreCase(data.at("/repository/full_name").asText()))
            return ResponseEntity.noContent().build();

        var numbers = new HashSet<Integer>();
        String event = request.getHeader("X-GitHub-Event");
        if ("pull_request".equals(event)) {
            numbers.add(data.path("number").asInt());
        } else if ("check_run".equals(event)) {
            var run = data.path("check_run");
            if (run.path("name").asText().startsWith("ReleaseBoard #")) return ResponseEntity.noContent().build();
            for (var pull : run.path("pull_requests")) numbers.add(pull.path("number").asInt());
        } else return ResponseEntity.noContent().build();
        if (numbers.contains(0) || numbers.size() > 100 || numbers.stream().anyMatch(n -> n < 0))
            return ResponseEntity.badRequest().build();
        for (int number : numbers) {
            try { enqueue(delivery + ":" + number, number); }
            catch (DuplicateKeyException duplicate) { /* Redelivery already queued. */ }
        }
        return ResponseEntity.accepted().build();
    }

    void reviewed(String user, String name, Evidence.PullRequest pr) {
        if (enabled() && publish && account.equals(user) && local.equals(name) && pr.github() != null
                && project.equalsIgnoreCase(pr.github().repository()))
            enqueue(UUID.randomUUID().toString(), pr.number());
    }

    void rulesChanged(String user, String name, String github) {
        if (!enabled() || !publish || !account.equals(user) || !local.equals(name)
                || !project.equalsIgnoreCase(github)) return;
        for (int pr : db.queryForList("select pr from rb_check_result where binding=?", Integer.class, binding))
            enqueue(UUID.randomUUID().toString(), pr);
    }

    private void enqueue(String id, int number) {
        db.update("insert into rb_github_job(delivery,binding,pr,due) values(?,?,?,?)",
                id, binding, number, System.currentTimeMillis());
    }
}

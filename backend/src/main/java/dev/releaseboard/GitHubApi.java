package dev.releaseboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.security.Principal;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import static dev.releaseboard.Evidence.*;

@RestController
@RequestMapping("/api/github")
class GitHubEndpoints {
    private final GitHubApi github;

    GitHubEndpoints(GitHubApi github) { this.github = github; }

    record ListInput(String repository, int page) {}
    record ImportInput(String url) {}

    @PostMapping("/pulls")
    List<GitHubApi.Item> browse(@RequestBody ListInput input, Principal user) {
        return github.browse(input.repository(), input.page(), user.getName());
    }

    @PostMapping("/import")
    PullRequest importPull(@RequestBody ImportInput input, Principal user) {
        return github.read(input.url(), user.getName());
    }
}

@RestControllerAdvice
class GitHubErrors {
    @ExceptionHandler(GitHubApi.Failure.class)
    org.springframework.http.ResponseEntity<?> error(GitHubApi.Failure failure) {
        return org.springframework.http.ResponseEntity.status(failure.status)
                .body(Map.of("message", failure.getMessage()));
    }
}

@org.springframework.stereotype.Service
class GitHubApi {
    private static final Pattern LINK = Pattern.compile(
            "https://github[.]com/([a-zA-Z0-9-]{1,39}/[a-zA-Z0-9_.-]{1,100})/pull/([1-9][0-9]{0,9})(?:/(?:files|commits|checks)?)?(?:[?#].*)?");
    private final Transport transport;
    interface Transport { JsonNode get(String path, String token); }

    private final GitHubTokens tokens;

    @Autowired GitHubApi(ObjectMapper mapper, GitHubTokens tokens) {
        this.tokens=tokens;
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        transport = (path, token) -> {
            var builder = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + path))
                    .timeout(Duration.ofSeconds(15)).header("Accept","application/vnd.github+json")
                    .header("User-Agent","ReleaseBoard");
            if (!token.isEmpty()) builder.header("Authorization","Bearer " + token);
            try {
                var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
                check(response.statusCode());
                return mapper.readTree(response.body());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new Failure(503,"Consulta interrompida.");
            } catch (IOException ex) {
                throw new Failure(502,"Falha de comunicação com o GitHub. Tente novamente.");
            }
        };
    }

    GitHubApi(Transport transport) { this.transport = transport; this.tokens=null; }

    static class Failure extends RuntimeException {
        final int status;
        Failure(int status, String message) { super(message); this.status = status; }
    }

    static void check(int status) {
        switch (status) {
            case 200 -> {}
            case 401 -> throw GitHubProvider.reconnect();
            case 403, 429 -> throw new Failure(429,"Confira o acesso da GitHub App ou aguarde a renovação do limite do GitHub.");
            case 404 -> throw new Failure(404,"PR não encontrado. Confira a instalação da GitHub App e o acesso ao repositório.");
            default -> throw new Failure(502,"Não foi possível consultar o GitHub.");
        }
    }

    record Request(String url, String token) {
        @Override public String toString() { return "GitHub import"; }
    }

    static boolean validRepository(String repo) {
        return repo != null && repo.matches("[a-zA-Z0-9-]{1,39}/[a-zA-Z0-9_.-]{1,100}")
                && !repo.endsWith("/.") && !repo.endsWith("/..");
    }

    record Browse(String repository, int page, String token) {
        @Override public String toString() { return "GitHub browse"; }
    }
    record Item(int number, String title, String author, String branch, boolean draft, String updated,
                String baseBranch, String sha, String baseSha) {}
    enum Lifecycle { OPEN, CLOSED, MERGED }
    record PullStatus(Item pull, Lifecycle state) {}

    private Item item(JsonNode row) {
        return new Item(row.path("number").asInt(), row.path("title").asText(),
                row.at("/user/login").asText("—"), row.at("/head/ref").asText(),
                row.path("draft").asBoolean(), row.path("updated_at").asText(),
                row.at("/base/ref").asText(), row.at("/head/sha").asText(), row.at("/base/sha").asText());
    }

    PullStatus status(String project, int number, String username) {
        if (!validRepository(project) || number <= 0) throw new Failure(400, "Projeto ou PR inválido.");
        var row = transport.get(project + "/pulls/" + number, tokens.access(username));
        return parseStatus(row, number);
    }

    PullStatus parseStatus(JsonNode row, int number) {
        var pull = item(row);
        if (pull.number() != number || !row.path("merged").isBoolean())
            throw new Failure(502, "O GitHub não confirmou o estado do PR.");
        boolean merged = row.get("merged").booleanValue();
        if ("closed".equals(row.path("state").asText()))
            return new PullStatus(pull, merged ? Lifecycle.MERGED : Lifecycle.CLOSED);
        if (!"open".equals(row.path("state").asText()) || merged
                || !pull.sha().matches("[a-f0-9]{40}") || !pull.baseSha().matches("[a-f0-9]{40}"))
            throw new Failure(502, "O GitHub não confirmou a revisão atual.");
        return new PullStatus(pull, Lifecycle.OPEN);
    }

    List<Item> browse(String repository, int page, String username) {
        return pulls(new Browse(repository, page, tokens.access(username)));
    }

    List<Item> pulls(Browse request) {
        String repo = request.repository();
        String token = Objects.toString(request.token(),"").strip();
        if (!validRepository(repo) || request.page()<1 || request.page()>10000 || !token.matches("[a-zA-Z0-9_.-]{0,512}"))
            throw new Failure(400,"Confira o repositório, a página e o token.");
        JsonNode rows;
        try {
            rows = transport.get(repo + "/pulls?state=open&sort=updated&direction=desc&per_page=10&page="
                    + request.page(),token);
        } catch (Failure ex) {
            if (ex.status==404) throw new Failure(404,"Repositório não encontrado ou sem permissão de leitura.");
            throw ex;
        }
        if (!rows.isArray()) throw new Failure(502,"Resposta inesperada do GitHub.");
        var items = new ArrayList<Item>();
        for (var row : rows) items.add(item(row));
        return items;
    }

    PullRequest read(String url, String username) {
        return load(new Request(url, tokens.access(username)));
    }

    PullRequest refreshChecks(PullRequest saved, String username) {
        var origin = saved.github();
        if (!validRepository(origin.repository())) throw new Failure(400, "Projeto GitHub inválido.");
        var unresolved = new TreeSet<String>();
        var ci = checks(origin.repository(), origin.sha(), tokens.access(username), unresolved);
        var updated = new GitHub(origin.repository(), origin.sha(), origin.title(),
                List.copyOf(unresolved), origin.baseSha());
        return new PullRequest(saved.number(), saved.files(), ci, saved.manual(), saved.note(), updated);
    }

    PullRequest load(Request request) {
        var link = LINK.matcher(Objects.toString(request.url(),"").strip());
        String token = Objects.toString(request.token(),"").strip();
        if (!link.matches() || link.group(1).endsWith("/.") || link.group(1).endsWith("/..")
                || Long.parseLong(link.group(2)) > Integer.MAX_VALUE || !token.matches("[a-zA-Z0-9_.-]{0,512}"))
            throw new Failure(400,"Confira a URL do PR e o formato do token.");
        String repo = link.group(1);
        String path = repo + "/pulls/" + link.group(2);
        var pr = transport.get(path,token);
        String head = pr.at("/head/sha").asText("");
        String base = pr.at("/base/sha").asText("");
        int count = pr.path("changed_files").asInt(-1);
        if (!head.matches("[a-f0-9]{40}") || !base.matches("[a-f0-9]{40}") || count < 1 || count > 3000)
            throw new Failure(422,"O PR precisa ter uma revisão válida e entre 1 e 3.000 arquivos.");
        var files = new LinkedHashSet<String>();
        var current = new HashSet<String>();
        for (int page=1; page<=(count+99)/100; page++) {
            var batch = transport.get(path+"/files?per_page=100&page="+page,token);
            if (!batch.isArray()) throw incomplete();
            for (var file : batch) {
                String name = file.path("filename").asText("");
                if (!current.add(name)) throw incomplete();
                files.add(name);
                if (file.hasNonNull("previous_filename")) files.add(file.get("previous_filename").asText());
            }
        }
        if (current.size()!=count) throw incomplete();
        if (files.stream().anyMatch(f -> f.contains("\n") || f.contains("\r")))
            throw new Failure(422,"Caminho incompatível com o editor de arquivos.");
        var unresolved = new TreeSet<String>();
        Map<String,Result> ci;
        try {
            ci = checks(repo,head,token,unresolved);
        } catch (Failure ex) {
            ci = null;
            unresolved.clear();
        }
        var end = transport.get(path,token);
        if (!head.equals(end.at("/head/sha").asText()) || !base.equals(end.at("/base/sha").asText())
                || count != end.path("changed_files").asInt(-1))
            throw new Failure(409,"O PR mudou durante a leitura. Importe novamente.");
        try {
            var origin = new GitHub(repo,head,end.path("title").asText("").strip(),List.copyOf(unresolved),base);
            return new PullRequest(Integer.parseInt(link.group(2)),List.copyOf(files),ci,Map.of(),null,origin);
        } catch (IllegalArgumentException ex) {
            throw new Failure(422,"O PR contém caminhos ou nomes incompatíveis com o ReleaseBoard.");
        }
    }

    private Failure incomplete() {
        return new Failure(502,"Lista de arquivos incompleta. Importe novamente.");
    }

    private Map<String,Result> checks(String repo, String sha, String token, Set<String> unresolved) {
        var data = new HashMap<String,Result>();
        var ids = new HashSet<Long>();
        var names = new HashSet<String>();
        int total = -1;
        for (int page=1; page<=10; page++) {
            var batch = transport.get(repo+"/commits/"+sha+"/check-runs?filter=latest&per_page=100&page="+page,token);
            int count = batch.path("total_count").asInt(-1);
            if (count<0 || count>1000 || (page>1 && total!=count) || !batch.path("check_runs").isArray())
                throw incomplete();
            total = count;
            for (var run : batch.get("check_runs")) {
                String name = run.path("name").asText("");
                long id = run.path("id").asLong();
                if (id<=0 || !ids.add(id) || name.isBlank() || !sha.equals(run.path("head_sha").asText()))
                    throw incomplete();
                if (name.startsWith("ReleaseBoard #")) continue;
                Outcome outcome = switch (run.path("conclusion").asText()) {
                    case "success" -> Outcome.PASSED;
                    case "failure","timed_out","startup_failure" -> Outcome.FAILED;
                    default -> null;
                };
                if (!names.add(name) || outcome==null || !"completed".equals(run.path("status").asText())) {
                    data.remove(name);
                    unresolved.add(name);
                } else {
                    data.put(name,new Result(outcome,"https://github.com/"+repo+"/runs/"+id));
                }
            }
            if (ids.size()==total) return data;
            if (batch.get("check_runs").size()<100) throw incomplete();
        }
        throw incomplete();
    }
}

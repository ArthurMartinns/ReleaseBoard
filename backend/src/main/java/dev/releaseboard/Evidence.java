package dev.releaseboard;

import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class Evidence {
    private Evidence() {}

    public enum Source { CI, MANUAL }
    public enum Outcome { PASSED, FAILED, NOT_APPLICABLE }
    public enum State { PASSED, FAILED, MISSING, UNAVAILABLE, NOT_APPLICABLE }

    public record Rule(String pattern, Source source, String check) {
        public Rule {
            require(source != null && named(check) && named(pattern), "Regra incompleta");
            String prefix = pattern.endsWith("/**") ? pattern.substring(0, pattern.length() - 3) : pattern;
            require(validPath(prefix) && !prefix.contains("*") && !prefix.contains("?"),
                    "Use caminho literal ou diretório seguido de /**");
        }

        boolean matches(String path) {
            return pattern.endsWith("/**")
                    ? path.startsWith(pattern.substring(0, pattern.length() - 2))
                    : path.equals(pattern);
        }
    }

    public record Result(Outcome outcome, String reference) {
        public Result {
            require(outcome != null && named(reference), "Informe resultado e referência");
            require(outcome != Outcome.NOT_APPLICABLE || reference.length() <= 2000,
                    "Justificativa muito longa");
        }
    }

    // Avaliações anteriores à revalidação não têm o SHA da base.
    public record GitHub(String repository, String sha, String title, List<String> unresolved, String baseSha) {
        public GitHub {
            require(repository != null && repository.matches("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")
                    && !repository.endsWith("/.") && !repository.endsWith("/..")
                    && sha != null && sha.matches("[a-f0-9]{40}") && named(title)
                    && (baseSha == null || baseSha.matches("[a-f0-9]{40}"))
                    && unresolved != null, "Origem GitHub inválida");
            unresolved = List.copyOf(unresolved);
        }
    }

    public record PullRequest(int number, List<String> files,
                              Map<String, Result> ci, Map<String, Result> manual, String note, GitHub github) {
        public PullRequest(int number, List<String> files, Map<String, Result> ci, Map<String, Result> manual) {
            this(number, files, ci, manual, null, null);
        }

        public PullRequest {
            note = note == null || note.isBlank() ? null : note.strip();
            require(note == null || note.length() <= 2000 && !note.contains("\0"), "Nota inválida");
            require(number > 0 && files != null && files.stream().allMatch(Evidence::validPath),
                    "Informe número positivo e caminhos relativos");
            files = files.stream().distinct().sorted().toList();
            ci = snapshot(ci);
            require(ci == null || ci.values().stream().noneMatch(r -> r.outcome() == Outcome.NOT_APPLICABLE),
                    "Somente testes manuais podem ser dispensados");
            manual = snapshot(manual);
        }

        private static Map<String, Result> snapshot(Map<String, Result> data) {
            if (data == null) return null;
            data.forEach((key, value) -> require(named(key) && value != null, "Resultado inválido"));
            return Map.copyOf(data);
        }
    }

    public record Finding(Rule rule, List<String> matchedFiles, State state,
                          String reason, Result evidence) {}

    public static List<Finding> evaluate(List<Rule> rules, PullRequest pr) {
        return rules.stream().map(rule -> {
            var files = pr.files().stream().filter(rule::matches).toList();
            if (files.isEmpty()) return null;
            var data = rule.source() == Source.CI ? pr.ci() : pr.manual();
            if (data == null) {
                return new Finding(rule, files, State.UNAVAILABLE, "Fonte indisponível", null);
            }
            if (rule.source() == Source.CI && pr.github() != null && pr.github().unresolved().contains(rule.check())) {
                return new Finding(rule, files, State.UNAVAILABLE, "Check sem resultado conclusivo", null);
            }
            var result = data.get(rule.check());
            if (result == null) {
                return new Finding(rule, files, State.MISSING, "Verificação sem registro", null);
            }
            return switch (result.outcome()) {
                case PASSED -> new Finding(rule, files, State.PASSED, "Verificação passou", result);
                case FAILED -> new Finding(rule, files, State.FAILED, "Verificação falhou", result);
                case NOT_APPLICABLE -> new Finding(rule, files, State.NOT_APPLICABLE, "Não se aplica", result);
            };
        }).filter(Objects::nonNull).toList();
    }

    private static boolean named(String value) {
        return value != null && !value.isBlank() && !value.contains("\0") && value.equals(value.strip());
    }

    private static boolean validPath(String path) {
        return named(path) && !path.contains("\\") && !path.contains("\0")
                && java.util.Arrays.stream(path.split("/", -1))
                    .noneMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}

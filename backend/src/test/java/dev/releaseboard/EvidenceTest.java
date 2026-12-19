package dev.releaseboard;

import dev.releaseboard.Evidence.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvidenceTest {
    private final Rule ci = new Rule("src/auth/**", Source.CI, "login");
    private final Rule manual = new Rule("src/auth/**", Source.MANUAL, "login");
    private final Result pass = new Result(Outcome.PASSED, "run/7");
    private final List<String> files = List.of("src/auth/token.java");

    @Test void matchesNestedPathsOnceAndSortsFiles() {
        var pr = new PullRequest(1, List.of("src/auth/z/x", "src/auth/a", "src/auth/a", "other"), null, null);
        var findings = Evidence.evaluate(List.of(ci), pr);
        assertEquals(1, findings.size());
        assertEquals(List.of("src/auth/a", "src/auth/z/x"), findings.getFirst().matchedFiles());
    }

    @Test void respectsDirectoryBoundariesAndCase() {
        var pr = new PullRequest(1, List.of("src/authz/a", "src/Auth/a", "src/auth"), null, null);
        assertTrue(Evidence.evaluate(List.of(ci), pr).isEmpty());
    }

    @Test void exactFileMatchesOnlyItself() {
        var rule = new Rule("README.md", Source.CI, "docs");
        assertTrue(rule.matches("README.md"));
        assertFalse(rule.matches("docs/README.md"));
    }

    @Test void keepsSourcesSeparateAndPreservesReference() {
        var pr = new PullRequest(1, files, Map.of("login", pass), Map.of());
        var findings = Evidence.evaluate(List.of(ci, manual), pr);
        assertEquals(State.PASSED, findings.getFirst().state());
        assertEquals(pass, findings.getFirst().evidence());
        assertEquals(State.MISSING, findings.getLast().state());
        assertNull(findings.getLast().evidence());
    }

    @Test void failedRunIsEvidence() {
        var failure = new Result(Outcome.FAILED, "run/8");
        var pr = new PullRequest(1, files, Map.of("login", failure), null);
        var finding = Evidence.evaluate(List.of(ci), pr).getFirst();
        assertEquals(State.FAILED, finding.state());
        assertEquals(failure, finding.evidence());
    }

    @Test void unavailableCiDoesNotHideManualResult() {
        var pr = new PullRequest(1, files, null, Map.of("login", pass));
        var findings = Evidence.evaluate(List.of(ci, manual), pr);
        assertEquals(State.UNAVAILABLE, findings.getFirst().state());
        assertEquals(State.PASSED, findings.getLast().state());
    }

    @Test void unrelatedCheckDoesNotSatisfyRule() {
        var pr = new PullRequest(1, files, Map.of("lint", pass), null);
        assertEquals(State.MISSING, Evidence.evaluate(List.of(ci), pr).getFirst().state());
    }

    @Test void rejectsAmbiguousInput() {
        assertThrows(IllegalArgumentException.class, () -> new Rule("src/*/a", Source.CI, "test"));
        assertThrows(IllegalArgumentException.class, () -> new Result(Outcome.PASSED, " "));
        assertThrows(IllegalArgumentException.class, () -> new PullRequest(1, List.of("src/../a"), null, null));
    }

    @Test void onlyManualChecksCanBeExemptedWithAReason() {
        var reason = new Result(Outcome.NOT_APPLICABLE, "Somente documentação");
        var pr = new PullRequest(1, files, Map.of(), Map.of("login", reason));
        var findings = Evidence.evaluate(List.of(ci, manual), pr);
        assertEquals(State.MISSING, findings.getFirst().state());
        assertEquals(State.NOT_APPLICABLE, findings.getLast().state());
        assertEquals(reason, findings.getLast().evidence());
        assertThrows(IllegalArgumentException.class, () ->
                new PullRequest(1, files, Map.of("login", reason), null));
        for (String invalid : List.of("", "  ", "a\0b", "a".repeat(2001))) {
            assertThrows(IllegalArgumentException.class, () -> new Result(Outcome.NOT_APPLICABLE, invalid));
        }
    }
}

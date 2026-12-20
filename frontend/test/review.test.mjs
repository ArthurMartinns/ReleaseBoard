import test from "node:test";
import assert from "node:assert/strict";
import { status, summarize, sameRevision, changeResult, uncoveredFiles, canSuggestRule } from "../src/review.mjs";

test("O atalho de regra respeita o vínculo e os padrões já cadastrados", () => {
  const repo = { github: "org/API", rules: [{ pattern: "src/**" }, { pattern: "README" }] };
  assert.ok(canSuggestRule("src2/app", repo, { repository: "org/api" }));
  assert.ok(canSuggestRule("readme", repo, null));
  assert.equal(canSuggestRule("guide", repo, { repository: "org/other" }), false);
  for (const path of ["src/app", "README", "docs/**", "a?b"]) {
    assert.equal(canSuggestRule(path, repo, null), false);
  }
});

test("Cada caminho sem regra aparece uma vez, mesmo com sobreposição de regras", () => {
  const files = ["src/a", "docs/a", "docs/a", "src/b"];
  const findings = [{ matchedFiles: ["src/a", "src/b"] }, { matchedFiles: ["src/a"] }];
  assert.deepEqual(uncoveredFiles(files, findings), ["docs/a"]);
  assert.deepEqual(uncoveredFiles(files, []), ["src/a", "docs/a", "src/b"]);
  assert.deepEqual(uncoveredFiles(["src/a"], findings), []);
});

const counts = (...states) => summarize(states.map((state) => ({ state })));

test("Dispensa não é aprovação e não esconde pendências", () => {
  assert.equal(status(counts()), "Sem regras aplicáveis");
  assert.equal(status(counts("PASSED")), "Aprovado");
  assert.equal(status(counts("NOT_APPLICABLE")), "Com dispensas");
  assert.equal(status(counts("PASSED", "NOT_APPLICABLE")), "Com dispensas");
  const mixed = counts("PASSED", "FAILED", "MISSING", "UNAVAILABLE", "NOT_APPLICABLE");
  assert.deepEqual(mixed, { checks: 5, passed: 1, pending: 3, exempted: 1 });
  assert.equal(status(mixed), "Com pendências");
});

test("Ao trocar entre dispensa e execução, exige um novo texto", () => {
  const pass = { check: "login", outcome: "PASSED", reference: "run/8" };
  const exempt = changeResult(pass, "NOT_APPLICABLE");
  assert.equal(exempt.reference, "");
  const executed = changeResult({ ...exempt, reference: "Só documentação" }, "PASSED");
  assert.equal(executed.reference, "");
  assert.equal(changeResult(pass, "FAILED").reference, "run/8");
});

test("Somente a mesma revisão pode reutilizar testes manuais", () => {
  const github = { repository: "org/project", sha: "a", baseSha: "b" };
  const draft = { number: 42, files: "a\nb", github };
  const current = { number: 42, files: ["a","b"], github, ci: {} };
  assert.ok(sameRevision(draft, current));
  for (const delta of [{ sha: "c" }, { baseSha: "c" }, { baseSha: null }, { repository: "org/docs" }]) {
    assert.equal(sameRevision({ ...draft, github: { ...github, ...delta } }, current), false);
  }
  assert.equal(sameRevision({ ...draft, github: null }, current), false);
  assert.equal(sameRevision(draft, { ...current, number: 43 }), false);
  assert.equal(sameRevision(draft, { ...current, files: ["a"] }), false);
});

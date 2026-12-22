import test from "node:test";
import assert from "node:assert/strict";
import { buildRows, unlisted } from "../src/monitor.mjs";

const review = {
  id: 8,
  repository: "api",
  prNumber: 12,
  project: "org/api",
  results: [{ source: "CI", check: "auth", state: "PASSED" }],
};
const entry = { pull: { number: 12, title: "Corrigir login" }, reviewId: 8 };
const project = { repository: "api", project: "Org/API", entries: [entry] };

test("A mudança detectada pelo webhook aparece até a próxima leitura ao vivo", () => {
  const stale = { ...review, githubChange: "HEAD" };
  assert.equal(buildRows([stale], [])[0].stage, "Desatualizado");
  assert.notEqual(buildRows([stale], [project])[0].stage, "Desatualizado");
});

test("Encerramento confirmado sai da fila até o PR reaparecer aberto", () => {
  const saved = { ...review, githubState: "CLOSED", rulesChanged: true };
  const archived = buildRows([saved], [])[0];
  assert.equal(archived.stage, "Fechado");
  assert.equal(archived.archived, true);
  const reopened = buildRows([saved], [project])[0];
  assert.equal(reopened.archived, false);
  assert.equal(reopened.stage, "Desatualizado");
  const merged = { ...project, entries: [{ ...entry, state: "MERGED" }] };
  assert.equal(buildRows([review], [merged])[0].stage, "Integrado");
  assert.equal(
    buildRows([{ ...review, githubState: "OPEN" }], [])[0].stage,
    "A conferir",
  );
});

test("Fora da página, consulta três PRs do vínculo começando pelos menos recentes", () => {
  const reviews = [
    review,
    { ...review, prNumber: 10, project: null },
    { ...review, prNumber: 11, project: "other/api" },
    { ...review, prNumber: 13, repository: "other" },
    { ...review, prNumber: 14, githubState: "MERGED" },
    { ...review, prNumber: 15, githubState: "CLOSED" },
    { ...review, prNumber: 16, githubCheckedAt: "2026-12-20" },
    { ...review, prNumber: 17, githubCheckedAt: "2026-12-19" },
    { ...review, prNumber: 18, githubCheckedAt: "2026-12-18" },
    { ...review, prNumber: 19 },
  ];
  const next = unlisted(reviews, { name: "api", github: "Org/API" }, [entry]);
  assert.deepEqual(
    next.map((r) => r.prNumber),
    [19, 18, 17],
  );
});

test("Consultas que falharam cedem a vez para os demais PRs na sincronização seguinte", () => {
  const reviews = [1, 2, 3, 4].map((id) => ({ ...review, id, prNumber: id }));
  const attempts = new Map([
    [1, 5],
    [2, 6],
    [3, 7],
  ]);
  const next = unlisted(
    reviews,
    { name: "api", github: "org/api" },
    [],
    attempts,
  );
  assert.deepEqual(
    next.map((r) => r.id),
    [4, 1, 2],
  );
});

test("Arquivos sem regra não alteram o resultado e só contam na revisão atual", () => {
  const partial = { ...review, uncovered: 2 };
  const current = buildRows([partial], [project])[0];
  assert.equal(current.stage, "Aprovado");
  assert.equal(current.uncovered, 2);
  assert.equal(buildRows([partial], [])[0].uncovered, 0);
  assert.equal(
    buildRows([{ ...partial, rulesChanged: true }], [project])[0].uncovered,
    0,
  );
});

test("Aprovação depende da revisão consultada e das regras atuais", () => {
  assert.equal(buildRows([review], [project])[0].stage, "Aprovado");
  assert.equal(buildRows([review], [])[0].stage, "A conferir");
  for (const change of ["HEAD", "BASE", "CI", "LEGACY"]) {
    const rows = buildRows(
      [review],
      [{ ...project, entries: [{ ...entry, change }] }],
    );
    assert.equal(rows.length, 1);
    assert.equal(rows[0].stage, "Desatualizado");
  }
  for (const delta of [{ reviewId: 9 }, { change: "UNAVAILABLE" }]) {
    assert.equal(
      buildRows(
        [review],
        [{ ...project, entries: [{ ...entry, ...delta }] }],
      )[0].stage,
      "A conferir",
    );
  }
  assert.equal(
    buildRows([{ ...review, rulesChanged: true }], [project])[0].stage,
    "Desatualizado",
  );
});

test("Origem e nome local evitam associar PRs diferentes pelo número", () => {
  const manual = {
    ...review,
    project: null,
    results: [{ state: "FAILED", check: "acesso" }],
  };
  const rows = buildRows([manual, { ...review, repository: "web" }], [project]);
  assert.deepEqual(
    rows.map((row) => row.stage),
    ["Falhou", "Sem avaliação", "A conferir"],
  );
  assert.equal(rows[0].reason, "acesso");
});

import test from "node:test";
import assert from "node:assert/strict";
import { buildRows } from "../src/monitor.mjs";

const review = {
  id: 8,
  repository: "api",
  prNumber: 12,
  project: "org/api",
  results: [{ source: "CI", check: "auth", state: "PASSED" }],
};
const entry = { pull: { number: 12, title: "Corrigir login" }, reviewId: 8 };
const project = { repository: "api", project: "Org/API", entries: [entry] };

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

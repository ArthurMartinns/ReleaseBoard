import test from "node:test";
import assert from "node:assert/strict";
import { compareVersions } from "../src/ruleDiff.mjs";

const auth = { pattern: "src/**", source: "CI", check: "auth" };
const docs = { pattern: "docs/**", source: "CI", check: "lint" };
const initial = { github: "org/api", rules: [auth, docs] };

test("Comparação identifica alteração de fonte, padrão e nome sem modificar a versão original", () => {
  for (const diff of [
    { source: "MANUAL" },
    { pattern: "src/api/**" },
    { check: "login" },
  ]) {
    const next = { ...auth, ...diff };
    const changes = compareVersions(initial, {
      ...initial,
      rules: [next, docs],
    });
    assert.deepEqual(changes, {
      added: [next],
      removed: [auth],
      reordered: false,
      linkChanged: false,
    });
  }
  assert.deepEqual(initial.rules, [auth, docs]);
});

test("Reordenação, remoção do vínculo e inserção de uma regra são independentes", () => {
  assert.deepEqual(
    compareVersions(initial, { github: null, rules: [docs, auth] }),
    {
      added: [],
      removed: [],
      reordered: true,
      linkChanged: true,
    },
  );
  const added = { ...auth, check: "lint" };
  assert.deepEqual(
    compareVersions(initial, { ...initial, rules: [added, auth, docs] }),
    {
      added: [added],
      removed: [],
      reordered: false,
      linkChanged: false,
    },
  );
});

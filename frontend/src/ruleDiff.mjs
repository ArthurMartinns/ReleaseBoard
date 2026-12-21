function key(rule) {
  return JSON.stringify([rule.pattern, rule.source, rule.check]);
}

export function compareVersions(before, after) {
  const oldKeys = new Set(before.rules.map(key));
  const newKeys = new Set(after.rules.map(key));
  const retained = [...oldKeys].filter((k) => newKeys.has(k));
  const current = [...newKeys].filter((k) => oldKeys.has(k));
  return {
    added: after.rules.filter((r) => !oldKeys.has(key(r))),
    removed: before.rules.filter((r) => !newKeys.has(key(r))),
    reordered: retained.some((k, i) => k !== current[i]),
    linkChanged: (before.github || "") !== (after.github || ""),
  };
}

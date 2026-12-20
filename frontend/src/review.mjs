export function status(row) {
  if (!row.checks) return "Sem regras aplicáveis";
  if (row.pending) return "Com pendências";
  return row.exempted ? "Com dispensas" : "Aprovado";
}

export function summarize(findings) {
  const checks = findings.length;
  const passed = findings.filter((f) => f.state === "PASSED").length;
  const exempted = findings.filter((f) => f.state === "NOT_APPLICABLE").length;
  return { checks, passed, exempted, pending: checks - passed - exempted };
}

export function uncoveredFiles(files, findings) {
  const matched = new Set(findings.flatMap((f) => f.matchedFiles));
  return [...new Set(files)].filter((path) => !matched.has(path));
}

export function canSuggestRule(path, repo, origin) {
  if (!repo || /[*?\r\n]/.test(path)) return false;
  if (origin && origin.repository.toLowerCase() !== repo.github?.toLowerCase())
    return false;
  return !repo.rules.some(({ pattern }) =>
    pattern.endsWith("/**")
      ? path.startsWith(pattern.slice(0, -2))
      : path === pattern,
  );
}

export function sameRevision(draft, current) {
  const origin = draft.github;
  const next = current.github;
  return !!(
    origin?.baseSha &&
    next &&
    origin.repository.toLowerCase() === next.repository.toLowerCase() &&
    Number(draft.number) === current.number &&
    origin.sha === next.sha &&
    origin.baseSha === next.baseSha &&
    draft.files === current.files.join("\n")
  );
}

export function changeResult(row, outcome) {
  const wasExempt = row.outcome === "NOT_APPLICABLE";
  const isExempt = outcome === "NOT_APPLICABLE";
  // Uma justificativa nunca serve de referência de execução, nem o inverso.
  return {
    ...row,
    outcome,
    reference: wasExempt === isExempt ? row.reference : "",
  };
}

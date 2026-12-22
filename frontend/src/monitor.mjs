import { status, summarize } from "./review.mjs";

const reasons = {
  HEAD: "Novo commit",
  BASE: "Base alterada",
  CI: "Resultado ou execução de CI mudou",
  LEGACY: "Importação antiga",
};

export const stages = [
  "Falhou",
  "Desatualizado",
  "Com pendências",
  "Sem avaliação",
  "A conferir",
  "Sem regras aplicáveis",
  "Com dispensas",
  "Aprovado",
];

const closed = { MERGED: "Integrado", CLOSED: "Fechado" };
export const archivedStages = Object.values(closed);

export function linked(review, repo) {
  return (
    !!review?.project &&
    review.repository === repo.name &&
    review.project.toLowerCase() === repo.github?.toLowerCase()
  );
}

export function unlisted(reviews, repo, entries, attempts = new Map()) {
  const listed = new Set(entries.map(({ pull }) => pull.number));
  const lastCheck = (r) =>
    Math.max(Date.parse(r.githubCheckedAt) || 0, attempts.get(r.id) || 0);
  return reviews
    .filter(
      (r) =>
        linked(r, repo) && !closed[r.githubState] && !listed.has(r.prNumber),
    )
    .sort((a, b) => lastCheck(a) - lastCheck(b))
    .slice(0, 3);
}

function classify(review, live) {
  if (!review)
    return ["Sem avaliação", live.pull.draft ? "Rascunho" : "Aberto no GitHub"];
  if (review.rulesChanged)
    return ["Desatualizado", "Regras aplicáveis mudaram"];
  if (!live && reasons[review.githubChange])
    return ["Desatualizado", reasons[review.githubChange]];
  if (live && live.reviewId === review.id && reasons[live.change])
    return ["Desatualizado", reasons[live.change]];
  if (
    review.project &&
    (!live || live.reviewId !== review.id || live.change === "UNAVAILABLE")
  )
    return [
      "A conferir",
      live ? "Consulta incompleta" : "Revisão fora da lista sincronizada",
    ];
  const failure = review.results.find((f) => f.state === "FAILED");
  if (failure) return ["Falhou", failure.check];
  const pending = review.results.find((f) =>
    ["MISSING", "UNAVAILABLE"].includes(f.state),
  );
  const hint = pending
    ? (pending.state === "MISSING" ? "Falta " : "Indisponível · ") +
      pending.check
    : "";
  return [status(summarize(review.results)), hint];
}

export function buildRows(reviews, projects) {
  const index = new Map();
  const key = (repo, number, project) =>
    [repo, number, project?.toLowerCase() || ""].join("#");
  for (const review of reviews) {
    const { repository, prNumber, project } = review;
    const id = key(repository, prNumber, project);
    index.set(id, { id, repository, prNumber, project, review });
  }
  for (const { repository, project, entries } of projects) {
    for (const live of entries) {
      const prNumber = live.pull.number;
      const id = key(repository, prNumber, project);
      index.set(id, {
        ...index.get(id),
        id,
        repository,
        project,
        prNumber,
        live,
      });
    }
  }
  return Array.from(index.values(), (row) => {
    const state = row.live ? row.live.state : row.review?.githubState;
    const archived = !!closed[state];
    const [stage, reason] = archived
      ? [closed[state], ""]
      : classify(row.review, row.live);
    const uncovered =
      archived || stage === "Desatualizado" || stage === "A conferir"
        ? 0
        : row.review?.uncovered || 0;
    const pull = row.live?.pull;
    const title =
      pull?.title ||
      row.review?.title ||
      row.review?.file ||
      "Avaliação manual";
    const updated = pull?.updated || row.review?.recordedAt;
    return { ...row, title, updated, stage, reason, archived, uncovered };
  }).sort(
    (a, b) =>
      stages.indexOf(a.stage) - stages.indexOf(b.stage) ||
      Date.parse(b.updated) - Date.parse(a.updated),
  );
}

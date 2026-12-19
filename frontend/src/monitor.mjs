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

function classify(review, live) {
  if (!review)
    return ["Sem avaliação", live.pull.draft ? "Rascunho" : "Aberto no GitHub"];
  if (review.rulesChanged)
    return ["Desatualizado", "Regras aplicáveis mudaram"];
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
    const [stage, reason] = classify(row.review, row.live);
    const pull = row.live?.pull;
    const title =
      pull?.title ||
      row.review?.title ||
      row.review?.file ||
      "Avaliação manual";
    const updated = pull?.updated || row.review?.recordedAt;
    return { ...row, title, updated, stage, reason };
  }).sort(
    (a, b) =>
      stages.indexOf(a.stage) - stages.indexOf(b.stage) ||
      Date.parse(b.updated) - Date.parse(a.updated),
  );
}

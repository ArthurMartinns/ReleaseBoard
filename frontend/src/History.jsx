import { useState } from "react";
import { Origin } from "./GitHubImport";
import { RuleSnapshot } from "./Versions";
import {
  canSuggestRule,
  status,
  summarize,
  uncoveredFiles,
} from "./review.mjs";
import { ChevronRight, GitPullRequest } from "lucide-react";

const date = (value) =>
  new Date(value).toLocaleString("pt-BR", {
    dateStyle: "short",
    timeStyle: "short",
  });

export function Recent({ history, open, go }) {
  if (!history.length) return null;
  return (
    <section className="panel mt-5">
      <div className="flex justify-between gap-2 mb-4">
        <h2>Atividade recente</h2>
        <button className="text-teal-300" onClick={() => go(3)}>
          Ver histórico
        </button>
      </div>
      <Rows rows={history.slice(0, 5)} open={open} />
    </section>
  );
}
function Rows({ rows, open }) {
  return (
    <div className="divide-y divide-zinc-800">
      {rows.map((r) => (
        <button
          key={r.id}
          onClick={() => open(r)}
          className="grid w-full text-left items-center grid-cols-[1fr_auto] md:grid-cols-[1fr_10rem_9rem_auto] py-4 gap-2 hover:bg-zinc-800/60"
        >
          <span className="flex gap-2 items-center min-w-0">
            <GitPullRequest size={16} className="shrink-0" />
            <span className="truncate">
              {r.repository} #{r.prNumber}
            </span>
          </span>
          <span
            className={
              r.pending
                ? "text-amber-300"
                : r.checks && !r.exempted
                  ? "text-teal-300"
                  : "text-zinc-400"
            }
          >
            {status(r)}
          </span>
          <span className="muted tabular-nums md:text-right">
            {date(r.recordedAt)}
          </span>
          <ChevronRight className="ml-auto" size={16} />
        </button>
      ))}
    </div>
  );
}

export function HistoryList({ history, open }) {
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState("");
  const rows = history.filter(
    (r) =>
      (!filter || status(r) === filter) &&
      (r.repository + " #" + r.prNumber)
        .toLowerCase()
        .includes(query.trim().toLowerCase()),
  );
  return (
    <section className="panel">
      <div className="grid sm:grid-cols-[1fr_14rem] gap-3 mb-4">
        <input
          aria-label="Pesquisar histórico"
          placeholder="Repositório ou número do PR"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
        <select
          aria-label="Estado"
          value={filter}
          onChange={(e) => setFilter(e.target.value)}
        >
          <option value="">Todos os estados</option>
          <option>Aprovado</option>
          <option>Com pendências</option>
          <option>Com dispensas</option>
          <option>Sem regras aplicáveis</option>
        </select>
      </div>
      {rows.length ? (
        <Rows rows={rows} open={open} />
      ) : (
        <p className="muted">Nenhuma avaliação encontrada.</p>
      )}
    </section>
  );
}

const colors = {
  PASSED: "text-teal-300",
  FAILED: "text-rose-300",
  MISSING: "text-amber-300",
  UNAVAILABLE: "text-zinc-300",
  NOT_APPLICABLE: "text-zinc-300",
};
const stateLabel = {
  PASSED: "Passou",
  FAILED: "Falhou",
  MISSING: "Sem registro",
  UNAVAILABLE: "Fonte indisponível",
  NOT_APPLICABLE: "Não se aplica",
};

function Comparison({ previous, findings, github, open }) {
  const key = ({ rule }) =>
    JSON.stringify([rule.source, rule.check, rule.pattern]);
  const before = new Map(previous.findings.map((f) => [key(f), f]));
  const after = new Map(findings.map((f) => [key(f), f]));
  const changes = [];
  const oldOrigin = previous.github;
  let revision;
  if (
    oldOrigin?.repository.toLowerCase() !== github?.repository.toLowerCase()
  ) {
    revision =
      "Origem alterada. Confira se as avaliações são do mesmo projeto.";
  } else if (github && oldOrigin.sha !== github.sha) {
    revision =
      "Novo commit · " +
      oldOrigin.sha.slice(0, 12) +
      " → " +
      github.sha.slice(0, 12);
  } else if (github && oldOrigin.baseSha !== github.baseSha) {
    revision = oldOrigin.baseSha
      ? "A base do PR mudou."
      : "A avaliação anterior não registrou a base do PR.";
  }
  for (const id of new Set([...before.keys(), ...after.keys()])) {
    const old = before.get(id);
    const next = after.get(id);
    const { rule } = next ?? old;
    let change;
    if (!old) change = "Nova exigência → " + stateLabel[next.state];
    else if (!next) change = "Deixou de ser exigida";
    else if (old.state !== next.state)
      change = stateLabel[old.state] + " → " + stateLabel[next.state];
    else if (old.evidence?.reference !== next.evidence?.reference)
      change =
        next.state === "NOT_APPLICABLE"
          ? "Justificativa atualizada"
          : "Referência atualizada";
    else continue;
    changes.push(
      <li key={id} className="flex flex-wrap gap-2 justify-between py-2">
        <span>
          {rule.check} · {rule.source} · {rule.pattern}
        </span>
        <span className="text-teal-200">{change}</span>
      </li>,
    );
  }
  return (
    <div className="rounded-lg bg-zinc-950 px-4 py-3 my-4">
      <div className="flex justify-between gap-3 flex-wrap">
        <h3 className="font-semibold">Desde a última avaliação</h3>
        <button
          className="text-teal-300 hover:underline"
          onClick={() => open(previous)}
        >
          Abrir anterior · {date(previous.recordedAt)}
        </button>
      </div>
      {revision && <p className="mt-2 text-amber-300">{revision}</p>}
      {changes.length ? (
        <ul className="divide-y divide-zinc-800 mt-2">{changes}</ul>
      ) : (
        <p className="muted mt-2">
          Mesmas exigências, resultados e referências.
        </p>
      )}
    </div>
  );
}

export function Report({
  report,
  ruleVersion,
  repo,
  pr,
  go,
  author,
  recordedAt,
  previous,
  open,
  githubVerified,
  addManual,
}) {
  const counts = summarize(report.findings);
  const uncovered = uncoveredFiles(pr.files, report.findings);
  return (
    <section
      className={
        go
          ? "grid gap-5 items-start xl:grid-cols-[minmax(0,1fr)_minmax(0,1.65fr)] wrap-anywhere"
          : "panel wrap-anywhere"
      }
    >
      <div className={go ? "panel" : undefined}>
        <div className="flex flex-wrap gap-2 justify-between items-center">
          <h2>
            {report.repository} / PR #{report.number}
          </h2>
          <span className="font-medium">{status(counts)}</span>
        </div>
        {recordedAt && (
          <p className="muted">
            {author} · {date(recordedAt)}
            {pr.github
              ? githubVerified
                ? " · GitHub consultado ao registrar"
                : " · Importação antiga sem revalidação"
              : " · Dados informados manualmente"}
          </p>
        )}
        {recordedAt && <RuleSnapshot version={ruleVersion} />}
        {counts.checks > 0 && (
          <dl className="flex gap-x-6 gap-y-2 flex-wrap my-4 tabular-nums">
            {[
              ["Aprovadas", counts.passed],
              ["Pendentes", counts.pending],
              ["Dispensadas", counts.exempted],
            ].map(([label, value]) => (
              <div key={label}>
                <dt className="muted">{label}</dt>
                <dd className="text-xl">{value}</dd>
              </div>
            ))}
          </dl>
        )}
        {uncovered.length > 0 && (
          <details className="my-4 border-l-2 border-amber-300 pl-3">
            <summary className="cursor-pointer text-amber-200">
              {uncovered.length === 1
                ? "1 arquivo sem regra"
                : uncovered.length + " arquivos sem regra"}
            </summary>
            <p className="muted mt-2">
              Estes caminhos não exigem verificações pelas regras desta
              avaliação.
            </p>
            {uncovered.map((path) => (
              <div
                className="flex flex-wrap items-baseline justify-between gap-2 mt-3"
                key={path}
              >
                <code>{path}</code>
                {go && canSuggestRule(path, repo, pr.github) && (
                  <button
                    type="button"
                    className="text-teal-300 hover:underline"
                    aria-label={"Criar regra para " + path}
                    onClick={() => go(4, { repo, pattern: path })}
                  >
                    Criar regra
                  </button>
                )}
              </div>
            ))}
          </details>
        )}
        {pr?.github && <Origin pr={pr} />}
        {pr?.note && (
          <p className="mt-4 whitespace-pre-wrap border-l-2 border-teal-300 pl-3">
            {pr.note}
          </p>
        )}
        {go && (
          <>
            <details className="py-4 mt-4 border-t border-zinc-800">
              <summary className="cursor-pointer">
                Todos os arquivos ({pr.files.length})
              </summary>
              {pr.files.map((path) => (
                <code className="block mt-2" key={path}>
                  {path}
                </code>
              ))}
            </details>
            <div className="flex gap-3 flex-wrap">
              <button
                className="primary"
                onClick={() => go(2, { name: report.repository, pr })}
              >
                Reavaliar PR
              </button>
              <button className="btn" onClick={() => go(3)}>
                Ver histórico
              </button>
            </div>
          </>
        )}
      </div>
      <div className={go ? "panel" : undefined}>
        {go && <h2 className="mb-4">Verificações ({counts.checks})</h2>}
        {previous && (
          <Comparison
            previous={previous}
            github={pr.github}
            findings={report.findings}
            open={open}
          />
        )}
        {!counts.checks && (
          <p className="my-4">
            Nenhuma regra se aplica aos arquivos informados.
          </p>
        )}
        {report.findings.map(
          ({ rule, evidence, matchedFiles, state, reason }, i) => (
            <article
              className="py-4 border-t border-zinc-800 grid gap-2"
              key={i}
            >
              <div className="flex flex-wrap justify-between gap-2">
                <b>{rule.check}</b>
                <span className={colors[state]}>{reason}</span>
              </div>
              <p className="muted">
                {rule.source} · {rule.pattern}
              </p>
              {matchedFiles.map((file) => (
                <code key={file}>{file}</code>
              ))}
              {evidence && (
                <p className="whitespace-pre-wrap">
                  {state === "NOT_APPLICABLE" ? "Justificativa" : "Referência"}{" "}
                  ·{" "}
                  {pr.github &&
                  rule.source === "CI" &&
                  /^https:\/\/github\.com\/[\w-]+\/[\w.-]+\/runs\/\d+$/.test(
                    evidence.reference,
                  ) ? (
                    <a
                      className="text-teal-300 hover:underline"
                      target="_blank"
                      rel="noreferrer"
                      href={evidence.reference}
                    >
                      {evidence.reference}
                    </a>
                  ) : (
                    evidence.reference
                  )}
                </p>
              )}
              {addManual && rule.source === "MANUAL" && state === "MISSING" && (
                <button
                  type="button"
                  className="btn justify-self-start"
                  onClick={() => addManual(rule.check)}
                >
                  Preencher teste manual
                </button>
              )}
            </article>
          ),
        )}
      </div>
    </section>
  );
}

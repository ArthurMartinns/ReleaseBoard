import { useState } from "react";
import { Origin } from "./GitHubImport";
import { ArrowUpRight, ChevronRight, GitPullRequest } from "lucide-react";

const date = (value) =>
  new Date(value).toLocaleString("pt-BR", {
    dateStyle: "short",
    timeStyle: "short",
  });
function status(row) {
  if (!row.checks) return "Sem regras aplicáveis";
  return row.pending ? "Com pendências" : "Aprovado";
}

export function Dashboard({ repos, history, open, go }) {
  const keys = new Set();
  const latest = history.filter((r) => {
    const key = r.repository + "#" + r.prNumber;
    if (keys.has(key)) return false;
    keys.add(key);
    return true;
  });
  const pending = latest.filter((r) => r.pending);
  const stats = [
    ["Repositórios", repos.length],
    ["PRs avaliados", latest.length],
    ["PRs com pendências", pending.length],
    ["PRs aprovados", latest.filter((r) => status(r) === "Aprovado").length],
  ];
  return (
    <div className="grid gap-6">
      <div className="grid grid-cols-2 xl:grid-cols-4 gap-3">
        {stats.map(([label, value]) => (
          <div className="panel" key={label}>
            <p className="muted">{label}</p>
            <p className="text-3xl font-semibold tabular-nums mt-3">{value}</p>
          </div>
        ))}
      </div>
      {!history.length ? (
        <section className="panel">
          <h2>
            {repos.length
              ? "Faça sua primeira avaliação"
              : "Configure seu primeiro repositório"}
          </h2>
          <p className="muted mt-2">
            {repos.length
              ? "Informe os arquivos e as evidências no formulário de avaliação."
              : "Defina qual teste é exigido para cada caminho. Depois, avalie um PR para começar o histórico."}
          </p>
          <button className="btn mt-5" onClick={() => go(repos.length ? 2 : 4)}>
            {repos.length ? "Avaliar PR" : "Configurar regras"}
            <ArrowUpRight size={16} />
          </button>
        </section>
      ) : (
        <>
          <section className="panel">
            <h2>PRs com pendências</h2>
            <p className="muted mt-1 mb-4">
              Última avaliação de cada PR por repositório.
            </p>
            {pending.length ? (
              <Rows rows={pending} open={open} />
            ) : (
              <p>Nenhuma pendência registrada.</p>
            )}
          </section>
          <section className="panel">
            <div className="flex justify-between gap-2 mb-4">
              <h2>Atividade recente</h2>
              <button className="text-teal-300" onClick={() => go(3)}>
                Ver histórico
              </button>
            </div>
            <Rows rows={history.slice(0, 5)} open={open} />
          </section>
        </>
      )}
    </div>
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
                : r.checks
                  ? "text-teal-300"
                  : "text-zinc-400"
            }
          >
            {status(r)}
          </span>
          <span className="muted">{date(r.recordedAt)}</span>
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
};
const stateLabel = {
  PASSED: "Passou",
  FAILED: "Falhou",
  MISSING: "Sem registro",
  UNAVAILABLE: "Fonte indisponível",
};

function Comparison({ previous, findings, open }) {
  const key = ({ rule }) =>
    JSON.stringify([rule.source, rule.check, rule.pattern]);
  const before = new Map(previous.findings.map((f) => [key(f), f]));
  const after = new Map(findings.map((f) => [key(f), f]));
  const changes = [];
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
      change = "Referência atualizada";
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

export function Report({ report, pr, go, author, recordedAt, previous, open }) {
  const passed = report.findings.filter((f) => f.state === "PASSED").length;
  return (
    <section className="panel wrap-anywhere">
      <h2>
        {report.repository} / PR #{report.number}
      </h2>
      {recordedAt && (
        <p className="muted">
          {author} · {date(recordedAt)}
        </p>
      )}
      {pr?.github && <Origin pr={pr} />}
      {pr?.note && (
        <p className="mt-4 whitespace-pre-wrap border-l-2 border-teal-300 pl-3">
          {pr.note}
        </p>
      )}
      {previous && (
        <Comparison
          previous={previous}
          findings={report.findings}
          open={open}
        />
      )}
      <p className="my-4">
        {report.findings.length
          ? "Verificações aprovadas · " +
            passed +
            " de " +
            report.findings.length
          : "Nenhuma regra se aplica aos arquivos informados."}
      </p>
      {report.findings.map(
        ({ rule, evidence, matchedFiles, state, reason }, i) => (
          <article className="py-4 border-t border-zinc-800 grid gap-2" key={i}>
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
            {evidence && <p>Referência · {evidence.reference}</p>}
          </article>
        ),
      )}
      {go && (
        <>
          <details className="py-4 border-t border-zinc-800">
            <summary className="cursor-pointer">
              Todos os arquivos ({pr.files.length})
            </summary>
            {pr.files.map((path) => (
              <code className="block mt-2" key={path}>
                {path}
              </code>
            ))}
          </details>
          <div className="flex gap-3 flex-wrap mt-4">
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
    </section>
  );
}

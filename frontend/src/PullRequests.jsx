import { useEffect, useState } from "react";
import { GitPullRequest, RefreshCw, ArrowUpRight } from "lucide-react";
import { api } from "./api";
import { buildRows, stages } from "./monitor.mjs";
import { sameRevision } from "./review.mjs";

const colors = {
  Falhou: "text-rose-300",
  Desatualizado: "text-amber-300",
  "Com pendências": "text-amber-200",
  Aprovado: "text-teal-300",
};
const fmt = new Intl.DateTimeFormat("pt-BR", {
  day: "2-digit",
  month: "short",
  hour: "2-digit",
  minute: "2-digit",
});
const needsReview = (row) =>
  [
    "Falhou",
    "Desatualizado",
    "Com pendências",
    "Sem avaliação",
    "A conferir",
  ].includes(row.stage);

function useMonitor(repos, csrf) {
  const [snapshot, setSnapshot] = useState({
    reviews: [],
    projects: [],
    errors: [],
  });
  const [loading, setLoading] = useState(false);
  const [pages, setPages] = useState(new Map());
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let stopped = false,
      running = false,
      next = 0;
    async function sync() {
      if (running || document.hidden || Date.now() < next) return;
      running = true;
      setLoading(true);
      const projects = [],
        errors = [];
      try {
        const reviews = await api("pull-requests");
        for (const repo of repos) {
          if (!repo.github) continue;
          const entries = [];
          try {
            let more = false;
            for (let page = 1; page <= (pages.get(repo.name) || 1); page++) {
              if (stopped) return;
              const batch = await api("github/monitor", csrf, {
                name: repo.name,
                project: repo.github,
                page,
              });
              entries.push(...batch);
              more = batch.length === 10;
              if (!more) break;
            }
            projects.push({
              repository: repo.name,
              project: repo.github,
              entries,
              more,
            });
          } catch (e) {
            errors.push(repo.name + " · " + e.message);
          }
        }
        if (!stopped)
          setSnapshot({ reviews, projects, errors, time: new Date() });
      } catch (e) {
        if (!stopped)
          setSnapshot((previous) => ({
            ...previous,
            projects: [],
            errors: [e.message],
          }));
      } finally {
        running = false;
        next = Date.now() + 300000;
        if (!stopped) setLoading(false);
      }
    }
    sync();
    const timer = setInterval(sync, 15000);
    document.addEventListener("visibilitychange", sync);
    return () => {
      stopped = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", sync);
    };
  }, [repos, csrf, pages, version]);
  return {
    ...snapshot,
    loading,
    refresh: () => setVersion((v) => v + 1),
    more: (name) =>
      setPages((prev) => new Map(prev).set(name, (prev.get(name) || 1) + 1)),
  };
}

function ratio(row, source) {
  if (!row.review || ["Desatualizado", "A conferir"].includes(row.stage))
    return "—";
  const checks = row.review.results.filter((f) => f.source === source);
  if (!checks.length) return "—";
  return (
    checks.filter((f) => f.state === "PASSED").length + "/" + checks.length
  );
}

function Queue({ rows, open, start }) {
  return (
    <div className="divide-y divide-zinc-800">
      {rows.map((row) => {
        const pull = row.live?.pull;
        const label = row.repository + " #" + row.prNumber;
        return (
          <article
            key={row.id}
            className="grid items-center grid-cols-[minmax(0,1fr)_auto] gap-2 md:gap-5 py-4 md:grid-cols-[minmax(0,1fr)_7rem_10rem_6rem]"
          >
            <div className="min-w-0 col-span-full md:col-span-1">
              <div className="flex gap-2 items-center">
                <GitPullRequest size={15} className="text-zinc-400 shrink-0" />
                <button
                  className="truncate text-left font-medium hover:underline"
                  onClick={() => (row.review ? open(row.review) : start(row))}
                >
                  {label}
                </button>
                {pull?.draft && <span className="muted">Rascunho</span>}
              </div>
              <p title={row.title} className="truncate mt-1">
                {row.title}
              </p>
              <p className="muted truncate">
                {pull &&
                  "@" +
                    pull.author +
                    " · " +
                    pull.branch +
                    " → " +
                    pull.baseBranch +
                    " · "}
                {row.updated && fmt.format(new Date(row.updated))}
              </p>
            </div>
            <div className="flex md:justify-end gap-4 tabular-nums min-w-0">
              {["CI", "MANUAL"].map((source) => (
                <div key={source} className="md:text-right">
                  <span className="muted md:block">
                    {source === "CI" ? "CI" : "Manual"}{" "}
                  </span>
                  {ratio(row, source)}
                </div>
              ))}
            </div>
            <div className="wrap-anywhere row-start-2 md:row-auto">
              <p className={colors[row.stage]}>{row.stage}</p>
              {row.reason && <p className="muted">{row.reason}</p>}
            </div>
            <button
              className="btn justify-self-end max-md:col-start-2 max-md:row-start-2 max-md:row-span-2"
              onClick={() => (pull ? start(row) : open(row.review))}
            >
              {pull ? (row.review ? "Reavaliar" : "Avaliar") : "Detalhes"}
            </button>
          </article>
        );
      })}
    </div>
  );
}

function RepositoryRisks({ rows, go }) {
  const groups = new Map();
  for (const row of rows) {
    const group = groups.get(row.repository) || {
      name: row.repository,
      total: 0,
      pending: 0,
    };
    group.total++;
    if (needsReview(row)) group.pending++;
    groups.set(row.repository, group);
  }
  const risks = [...groups.values()]
    .filter((g) => g.pending)
    .sort((a, b) => b.pending - a.pending);
  if (!risks.length) return null;
  return (
    <section className="panel">
      <h2>Revisão por repositório</h2>
      <p className="muted mt-1">
        PRs que precisam de revisão sobre o total monitorado
      </p>
      <div className="mt-3 grid gap-x-8 md:grid-cols-2">
        {risks.map(({ name, total, pending }) => (
          <button
            key={name}
            className="grid text-left gap-2 py-3 min-w-0 hover:text-teal-200"
            onClick={() => go(7, { stage: "attention", repository: name })}
          >
            <span className="flex justify-between gap-3">
              <span className="truncate">{name}</span>
              <span className="tabular-nums shrink-0">
                {pending} de {total}
              </span>
            </span>
            <span className="h-1 bg-zinc-800 rounded-full overflow-hidden">
              <span
                className="block h-full bg-teal-300"
                style={{ width: (100 * pending) / total + "%" }}
              />
            </span>
          </button>
        ))}
      </div>
    </section>
  );
}

export default function PullRequests({
  repos,
  csrf,
  open,
  go,
  execute,
  overview,
  initial,
}) {
  const sync = useMonitor(repos, csrf);
  const [query, setQuery] = useState("");
  const [repository, setRepository] = useState("");
  const [stage, setStage] = useState(initial.stage || "");
  useEffect(() => {
    setQuery("");
    setRepository(initial.repository || "");
    setStage(initial.stage || "");
  }, [initial]);
  const rows = buildRows(sync.reviews, sync.projects);
  const attention = rows.filter(needsReview);
  const filtered = rows.filter((row) => {
    const pull = row.live?.pull;
    const haystack = [
      row.repository,
      row.project,
      "#" + row.prNumber,
      row.title,
      pull?.author,
      pull?.branch,
      pull?.baseBranch,
      row.reason,
    ].join(" ");
    return (
      (!repository || row.repository === repository) &&
      (!stage ||
        (stage === "attention" ? needsReview(row) : row.stage === stage)) &&
      haystack.toLowerCase().includes(query.trim().toLowerCase())
    );
  });
  function start(row) {
    execute(async () => {
      const url = "https://github.com/" + row.project + "/pull/" + row.prNumber;
      const pr = await api("github/import", csrf, { url });
      if (row.review) {
        const old = await api("history/" + row.review.id);
        if (sameRevision({ ...old.pr, files: old.pr.files.join("\n") }, pr))
          pr.manual = old.pr.manual;
      }
      go(2, { name: row.repository, pr }, true);
    });
  }
  const stats = [
    ["PRs monitorados", "", rows.length],
    ["Precisam de revisão", "attention", attention.length],
    ["Com falha", "Falhou", rows.filter((r) => r.stage === "Falhou").length],
    [
      "Aprovados",
      "Aprovado",
      rows.filter((r) => r.stage === "Aprovado").length,
    ],
  ];
  const shown = overview ? attention.slice(0, 5) : filtered;
  return (
    <div className="grid min-w-0 gap-5">
      <div className="flex flex-wrap gap-3 items-center justify-between">
        <p className="muted" role="status">
          {sync.loading
            ? "Sincronizando…"
            : sync.time
              ? "Consulta às " + sync.time.toLocaleTimeString("pt-BR")
              : "Aguardando consulta"}{" "}
          · A cada 5 min
        </p>
        <button className="btn" disabled={sync.loading} onClick={sync.refresh}>
          <RefreshCw size={15} />
          Sincronizar
        </button>
      </div>
      {sync.errors.map((error) => (
        <p className="text-amber-300 wrap-anywhere" key={error} role="alert">
          {error}
        </p>
      ))}
      {overview && (
        <div className="grid grid-cols-2 md:grid-cols-4 gap-px rounded-xl overflow-hidden bg-zinc-800">
          {stats.map(([label, filter, count]) => (
            <button
              key={label}
              className="bg-zinc-900 hover:bg-zinc-800 text-left p-4"
              onClick={() => go(7, { stage: filter })}
            >
              <span className="muted">{label}</span>
              <span className="block text-2xl tabular-nums mt-2">
                {sync.time ? count : "—"}
              </span>
            </button>
          ))}
        </div>
      )}
      <section className="panel">
        <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
          <h2>
            {overview ? "Prioridades de revisão" : "Resultados"} ·{" "}
            {overview ? attention.length : filtered.length}
          </h2>
          {overview && (
            <button
              className="flex gap-1 items-center text-teal-300"
              onClick={() => go(7)}
            >
              Todos os PRs <ArrowUpRight size={15} />
            </button>
          )}
        </div>
        {!overview && (
          <div className="grid gap-3 md:grid-cols-[minmax(0,1fr)_12rem_12rem] mb-4">
            <input
              aria-label="Buscar PR"
              placeholder="Número, título, autor ou branch"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
            <select
              aria-label="Repositório"
              value={repository}
              onChange={(e) => setRepository(e.target.value)}
            >
              <option value="">Todos os repositórios</option>
              {repos.map((r) => (
                <option key={r.name}>{r.name}</option>
              ))}
            </select>
            <select
              aria-label="Situação"
              value={stage}
              onChange={(e) => setStage(e.target.value)}
            >
              <option value="">Todas as situações</option>
              <option value="attention">Precisam de revisão</option>
              {stages.map((s) => (
                <option key={s}>{s}</option>
              ))}
            </select>
          </div>
        )}
        {shown.length ? (
          <>
            <p className="muted">
              Testes aprovados por fonte · última avaliação
            </p>
            <Queue rows={shown} open={open} start={start} />
          </>
        ) : (
          <p className="muted">
            {sync.loading
              ? "Consultando PRs…"
              : sync.errors.length
                ? "Consulta incompleta. Tente sincronizar novamente."
                : overview
                  ? "Nenhuma pendência encontrada."
                  : "Nenhum PR encontrado."}
          </p>
        )}
        {!overview &&
          sync.projects
            .filter(
              (p) => p.more && (!repository || repository === p.repository),
            )
            .map((p) => (
              <button
                key={p.repository}
                className="btn mt-3 wrap-anywhere"
                disabled={sync.loading}
                onClick={() => sync.more(p.repository)}
              >
                Carregar mais de {p.repository}
              </button>
            ))}
        {overview && sync.projects.some((p) => p.more) && (
          <p className="muted">
            Há mais PRs abertos. Carregue as próximas páginas na central.
          </p>
        )}
        {!repos.some((r) => r.github) && (
          <button
            className="mt-4 text-teal-300"
            onClick={() => go(repos.length ? 1 : 4)}
          >
            {repos.length
              ? "Vincular projeto do GitHub"
              : "Configurar primeiro repositório"}
          </button>
        )}
      </section>
      {overview && <RepositoryRisks rows={rows} go={go} />}
    </div>
  );
}

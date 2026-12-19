import { useState, useEffect } from "react";
import {
  LayoutDashboard,
  FolderGit2,
  History,
  GitPullRequest,
  LogOut,
  Link2,
  Plus,
} from "lucide-react";
import Brand from "./Brand";
import GitHubConnection from "./GitHubConnection";
import { api } from "./api";
import { Dashboard, HistoryList, Report } from "./History";
import { Repositories, RuleEditor, Review } from "./Editors";

const pages = [
  ["Visão geral", LayoutDashboard],
  ["Repositórios", FolderGit2],
  ["Avaliar PR", GitPullRequest],
  ["Histórico", History],
];

export default function Workspace({ session, logout }) {
  const [screen, setScreen] = useState({
    id: new URLSearchParams(location.search).has("github") ? 6 : 0,
  });
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [notice, setNotice] = useState("");
  async function refresh() {
    const [repos, history] = await Promise.all([
      api("repositories"),
      api("history"),
    ]);
    setData({ repos, history });
  }
  useEffect(() => {
    refresh().catch((e) => setError(e.message));
  }, []);
  useEffect(() => {
    if (!dirty) return;
    const warn = (e) => {
      e.preventDefault();
      e.returnValue = true;
    };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);
  function signOut() {
    if (!busy && (!dirty || confirm("Descartar alterações não salvas e sair?")))
      logout();
  }
  function go(id, params = {}, saved = false) {
    if (id === screen.id && id < 4) return;
    if (busy && !saved) return;
    if (!saved && dirty && !confirm("Descartar alterações não salvas?")) return;
    setDirty(false);
    setError("");
    setNotice("");
    setScreen({ id, ...params });
    window.scrollTo(0, 0);
  }
  async function execute(task) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await task();
    } catch (e) {
      setError(e.message);
      window.scrollTo(0, 0);
    } finally {
      setBusy(false);
    }
  }
  function open(row) {
    execute(async () =>
      go(5, { detail: await api("history/" + row.id), row }, true),
    );
  }
  async function save(repo) {
    await api(
      "repositories/" +
        repo.name +
        "?github=" +
        encodeURIComponent(repo.github),
      session.csrf,
      repo.rules,
      "PUT",
    );
    go(1, {}, true);
    setNotice("Regras salvas em " + repo.name + ".");
    await refresh();
  }
  async function evaluate(name, pr, preview) {
    const repo = data.repos.find((r) => r.name === name);
    const report = await api(
      "repositories/" + name + (preview ? "/preview" : "/evaluations"),
      session.csrf,
      preview ? { rules: repo.rules, pr } : pr,
    );
    if (!preview) {
      go(5, { detail: { report, pr } }, true);
      setNotice("Avaliação registrada no histórico.");
      const [detail] = await Promise.all([
        api("history/" + report.id),
        refresh(),
      ]);
      setScreen({ id: 5, detail });
    }
    return report;
  }
  const props = {
    ...data,
    go,
    open,
    execute,
    changed: () => {
      setDirty(true);
      setNotice("");
      setError("");
    },
  };
  const active = screen.id === 4 ? 1 : screen.id === 5 ? 3 : screen.id;
  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[232px_minmax(0,1fr)]">
      <aside className="lg:sticky lg:top-0 lg:h-dvh bg-zinc-900/60 border-b lg:border-r border-zinc-800 px-4 py-5 flex flex-col">
        <div className="px-2 flex items-center justify-between">
          <Brand />
          <button className="lg:hidden" aria-label="Sair" onClick={signOut}>
            <LogOut size={18} />
          </button>
        </div>
        <nav className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-1 gap-1 mt-6 lg:mt-12">
          {pages.map(([name, Icon], id) => (
            <button
              key={name}
              onClick={() => go(id)}
              aria-current={active === id ? "page" : undefined}
              className="flex gap-2.5 items-center px-2.5 py-3 rounded-lg text-zinc-400 hover:bg-zinc-800 aria-[current=page]:bg-zinc-800 aria-[current=page]:text-teal-200"
            >
              <Icon size={17} />
              {name}
            </button>
          ))}
          <button
            onClick={() => go(6)}
            aria-current={active === 6 ? "page" : undefined}
            className="flex gap-2.5 items-center px-2.5 py-3 rounded-lg text-zinc-400 hover:bg-zinc-800 aria-[current=page]:bg-zinc-800 aria-[current=page]:text-teal-200"
          >
            <Link2 size={17} /> GitHub
          </button>
        </nav>
        <div className="hidden lg:flex mt-auto pt-5 border-t border-zinc-800 items-center gap-2 justify-between">
          <span className="truncate">{session.username}</span>
          <button className="btn" onClick={signOut}>
            <LogOut size={15} />
            Sair
          </button>
        </div>
      </aside>
      <main className="w-full max-w-7xl mx-auto min-w-0 p-4 sm:p-8 xl:p-12">
        <div className="flex flex-wrap items-center justify-between mb-7 gap-4">
          <h1>
            {screen.id === 6
              ? "GitHub"
              : pages[screen.id]?.[0] ||
                (screen.id === 4
                  ? screen.repo
                    ? "Editar regras"
                    : "Novo repositório"
                  : "Detalhes da avaliação")}
          </h1>
          {(screen.id === 0 || screen.id === 1) && data && (
            <button
              className="primary"
              onClick={() => go(screen.id === 1 || !data.repos.length ? 4 : 2)}
            >
              <Plus size={17} />
              {screen.id === 1 || !data.repos.length
                ? "Novo repositório"
                : "Avaliar PR"}
            </button>
          )}
        </div>
        {error && (
          <p role="alert" className="mb-5 text-rose-300">
            {error}{" "}
            <button className="underline" onClick={() => execute(refresh)}>
              Atualizar dados
            </button>
          </p>
        )}
        {notice && (
          <p role="status" className="text-teal-300 mb-5">
            {notice}
          </p>
        )}
        {busy && (
          <p role="status" className="mb-4 muted">
            Processando…
          </p>
        )}
        {!data && !error && <p>Carregando…</p>}
        {data && (
          <fieldset disabled={busy} className="min-w-0">
            {screen.id === 6 && (
              <GitHubConnection csrf={session.csrf} execute={execute} go={go} />
            )}
            {screen.id === 0 && <Dashboard {...props} />}
            {screen.id === 1 && <Repositories {...props} />}
            {screen.id === 2 && (
              <Review
                {...props}
                initial={screen}
                evaluate={evaluate}
                csrf={session.csrf}
              />
            )}
            {screen.id === 3 && <HistoryList {...props} />}
            {screen.id === 4 && (
              <RuleEditor {...props} repo={screen.repo} save={save} />
            )}
            {screen.id === 5 && (
              <Report {...screen.detail} open={open} go={go} />
            )}
          </fieldset>
        )}
      </main>
    </div>
  );
}

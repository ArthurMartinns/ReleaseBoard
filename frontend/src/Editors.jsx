import { useEffect, useRef, useState } from "react";
import { FolderGit2, Plus, Trash2 } from "lucide-react";
import { Report } from "./History";
import { RuleChanges } from "./Versions";
import GitHubImport from "./GitHubImport";
import { changeResult } from "./review.mjs";

const blankRule = { pattern: "", source: "CI", check: "" };
const blankResult = { check: "", outcome: "PASSED", reference: "" };
const sources = { ci: "Integração contínua", manual: "Teste manual" };
const exampleRules = [
  { pattern: "src/auth/**", source: "CI", check: "auth" },
  { pattern: "src/auth/**", source: "MANUAL", check: "guest-login" },
];

export function Repositories({ repos, go, history, showVersions }) {
  const [query, setQuery] = useState("");
  const rows = repos.filter((r) =>
    r.name.toLowerCase().includes(query.toLowerCase()),
  );
  return (
    <div className="grid gap-4">
      <input
        aria-label="Buscar repositório"
        value={query}
        placeholder="Buscar repositório"
        onChange={(e) => setQuery(e.target.value)}
      />
      {!rows.length && <p className="muted">Nenhum repositório encontrado.</p>}
      {rows.map((repo) => {
        const count = history.filter((r) => r.repository === repo.name).length;
        return (
          <section
            className="panel flex items-center flex-wrap justify-between gap-4"
            key={repo.name}
          >
            <div className="min-w-0">
              <h2 className="flex items-center gap-2 wrap-anywhere">
                <FolderGit2 size={18} className="text-teal-300 shrink-0" />
                {repo.name}
              </h2>
              {repo.github && (
                <a
                  className="block mt-2 text-teal-300 hover:underline wrap-anywhere"
                  href={"https://github.com/" + repo.github}
                  target="_blank"
                  rel="noreferrer"
                >
                  {repo.github}
                </a>
              )}
              <p className="muted mt-2">
                {repo.rules.length}{" "}
                {repo.rules.length === 1 ? "regra" : "regras"} · {count}{" "}
                {count === 1 ? "avaliação" : "avaliações"} · v{repo.version}
              </p>
            </div>
            <div className="flex gap-2 flex-wrap">
              <button className="btn" onClick={() => showVersions(repo.name)}>
                Versões
              </button>
              <button className="btn" onClick={() => go(4, { repo })}>
                Editar regras
              </button>
              <button
                className="btn"
                onClick={() => go(2, { name: repo.name })}
              >
                Avaliar PR
              </button>
            </div>
          </section>
        );
      })}
    </div>
  );
}

function Fields({ items, update, rules = false, checks = [], listId }) {
  const blank = rules ? blankRule : blankResult;
  function change(i, key, value) {
    update(
      items.map((row, j) => {
        if (i !== j) return row;
        if (key === "outcome") return changeResult(row, value);
        return { ...row, [key]: value };
      }),
    );
  }
  return (
    <div className="grid gap-3 min-w-0">
      {!rules && (
        <datalist id={listId}>
          {checks.map((c) => (
            <option key={c} value={c} />
          ))}
        </datalist>
      )}
      {items.map((item, i) => (
        <div
          key={i}
          className="grid gap-2 items-end border-b border-zinc-800 pb-4 sm:grid-cols-[minmax(0,1fr)_9rem_minmax(0,1fr)_auto]"
        >
          {rules ? (
            <>
              <label>
                Caminho
                <input
                  required
                  placeholder="src/auth/**"
                  value={item.pattern}
                  onChange={(e) => change(i, "pattern", e.target.value)}
                />
              </label>
              <label>
                Fonte
                <select
                  value={item.source}
                  onChange={(e) => change(i, "source", e.target.value)}
                >
                  <option>CI</option>
                  <option value="MANUAL">Manual</option>
                </select>
              </label>
              <label>
                Verificação
                <input
                  required
                  value={item.check}
                  placeholder="auth"
                  onChange={(e) => change(i, "check", e.target.value)}
                />
              </label>
            </>
          ) : (
            <>
              <label
                className={
                  item.outcome === "NOT_APPLICABLE" ? "sm:col-span-2" : ""
                }
              >
                Verificação
                <input
                  required
                  list={listId}
                  value={item.check}
                  onChange={(e) => change(i, "check", e.target.value)}
                />
              </label>
              <label>
                Resultado
                <select
                  required
                  autoFocus={item.outcome === ""}
                  value={item.outcome}
                  onChange={(e) => change(i, "outcome", e.target.value)}
                >
                  {!item.outcome && <option value="">Escolha</option>}
                  <option value="PASSED">Passou</option>
                  <option value="FAILED">Falhou</option>
                  {listId === "manual" && (
                    <option value="NOT_APPLICABLE">Não se aplica</option>
                  )}
                </select>
              </label>
              {item.outcome === "NOT_APPLICABLE" ? (
                <label className="sm:row-start-2 sm:col-span-full">
                  Justificativa
                  <textarea
                    required
                    rows={2}
                    maxLength={2000}
                    placeholder="Por que este teste não se aplica à mudança?"
                    value={item.reference}
                    onChange={(e) => change(i, "reference", e.target.value)}
                  />
                </label>
              ) : (
                <label>
                  Referência
                  <input
                    required
                    pattern=".*\S.*"
                    placeholder="Link ou registro"
                    value={item.reference}
                    onChange={(e) => change(i, "reference", e.target.value)}
                  />
                </label>
              )}
            </>
          )}
          <button
            type="button"
            className="btn justify-self-end p-3"
            aria-label="Remover linha"
            onClick={() => update(items.filter((_, j) => j !== i))}
          >
            <Trash2 size={16} />
          </button>
        </div>
      ))}
      <button
        className="btn justify-self-start"
        type="button"
        onClick={() => update([...items, blank])}
      >
        <Plus size={15} />
        {rules ? "Adicionar regra" : "Adicionar evidência"}
      </button>
    </div>
  );
}

export function RuleEditor({
  repo,
  repos,
  pattern,
  save,
  execute,
  changed,
  go,
}) {
  const [name, setName] = useState(repo?.name ?? "");
  const [rules, setRules] = useState(() =>
    pattern
      ? [{ ...blankRule, pattern }, ...repo.rules]
      : (repo?.rules ?? [blankRule]),
  );
  const [github, setGithub] = useState(repo?.github ?? "");
  const current = repos.find((r) => r.name === name);
  const stale = current && current.version !== repo?.version;
  function submit(e) {
    e.preventDefault();
    execute(async () => {
      if (stale) throw Error("Carregue a versão atual antes de salvar.");
      if (!rules.length) throw Error("Adicione pelo menos uma regra.");
      const project = github
        .trim()
        .replace(/^https:\/\/github\.com\//i, "")
        .replace(/\/$/, "");
      if (
        github.trim() &&
        (!/^[a-zA-Z0-9-]{1,39}\/[a-zA-Z0-9_.-]{1,100}$/.test(project) ||
          /\/\.{1,2}$/.test(project))
      )
        throw Error("Informe o projeto no formato organização/repositório.");
      if (
        repo?.github &&
        project.toLowerCase() !== repo.github.toLowerCase() &&
        !confirm(
          "Alterar o vínculo? O histórico antigo continuará agrupado pelo número do PR.",
        )
      )
        return;
      if (repo && !confirm("Substituir as regras de " + name + "?")) return;
      await save({
        name,
        version: repo?.version ?? 0,
        github: project,
        rules: rules.map((r) => ({
          ...r,
          pattern: r.pattern.trim(),
          check: r.check.trim(),
        })),
      });
    });
  }
  return (
    <form className="panel grid gap-6" onSubmit={submit}>
      {stale && (
        <section
          role="alert"
          className="border-l-2 border-amber-300 pl-4 wrap-anywhere"
        >
          <h2>Já existe uma versão mais recente · v{current.version}</h2>
          <p className="muted mt-1">
            Seu rascunho foi mantido. Veja o que mudou antes de carregar as
            regras atuais.
          </p>
          {repo && <RuleChanges before={repo} after={current} />}
          <button
            type="button"
            className="btn mt-3"
            onClick={() => go(4, { repo: current })}
          >
            Carregar v{current.version}
          </button>
        </section>
      )}
      <label>
        Repositório
        <input
          required
          pattern="[a-zA-Z0-9_\-]+"
          maxLength={222}
          placeholder="minha-api"
          readOnly={!!repo}
          value={name}
          onChange={(e) => {
            changed();
            setName(e.target.value);
          }}
        />
      </label>
      <label>
        Projeto no GitHub (opcional)
        <input
          placeholder="github/docs"
          value={github}
          onChange={(e) => {
            changed();
            setGithub(e.target.value);
          }}
        />
        <span className="muted">
          Cole a URL do repositório ou use organização/repositório. Deixe em
          branco para remover o vínculo.
        </span>
      </label>
      <div>
        <h2>Regras de verificação{repo && " · v" + repo.version}</h2>
        <p className="muted mt-1">
          Use um arquivo exato ou termine o diretório com /** para incluir
          subpastas.
        </p>
      </div>
      {!repo && (
        <button
          type="button"
          className="text-teal-300 justify-self-start"
          onClick={() => {
            if (
              rules.some((r) => r.pattern || r.check) &&
              !confirm("Substituir o rascunho pelas regras de exemplo?")
            )
              return;
            changed();
            setName(name || "demo");
            setRules(exampleRules);
          }}
        >
          Usar regras de exemplo
        </button>
      )}
      <Fields
        items={rules}
        rules
        update={(v) => {
          changed();
          setRules(v);
        }}
      />
      <div className="flex flex-wrap gap-3">
        <button className="primary" disabled={stale}>
          Salvar regras
        </button>
        <button className="btn" type="button" onClick={() => go(1)}>
          Cancelar
        </button>
      </div>
    </form>
  );
}

function draftFrom(pr) {
  const d = { number: pr?.number ?? "", files: pr?.files.join("\n") ?? "" };
  d.github = pr?.github;
  for (const key in sources) {
    d[key + "Enabled"] = !pr || pr[key] != null;
    d[key] = Object.entries(pr?.[key] ?? {}).map(([check, result]) => ({
      check,
      ...result,
    }));
  }
  return d;
}

function results(d, key) {
  if (!d[key + "Enabled"]) return null;
  if (d[key].some((r) => r.outcome === "NOT_APPLICABLE" && !r.reference.trim()))
    throw Error("Justifique por que o teste manual não se aplica.");
  const entries = d[key].map((r) => [
    r.check.trim(),
    { outcome: r.outcome, reference: r.reference.trim() },
  ]);
  if (new Set(entries.map(([check]) => check)).size !== entries.length)
    throw Error("Verificação repetida em " + sources[key]);
  return Object.fromEntries(entries);
}

export function Review({
  initial,
  repos,
  evaluate,
  execute,
  changed,
  go,
  csrf,
}) {
  const [name, setName] = useState(initial.name ?? repos[0]?.name);
  const [draft, setDraft] = useState(() => draftFrom(initial.pr));
  const [report, setReport] = useState();
  const repo = repos.find((r) => r.name === name);
  const [reviewedVersion, setReviewedVersion] = useState(repo?.version);
  const changedVersion = reviewedVersion !== repo?.version;
  const previewRef = useRef(null);
  useEffect(() => {
    if (report) previewRef.current?.scrollIntoView({ block: "nearest" });
  }, [report]);
  if (!repo)
    return (
      <section className="panel">
        <p className="mb-4">
          Cadastre as regras de um repositório para avaliar seu primeiro PR.
        </p>
        <button className="primary" onClick={() => go(4)}>
          Novo repositório
        </button>
      </section>
    );
  function change(key, value) {
    changed();
    setReport(null);
    setDraft({ ...draft, [key]: value });
  }
  function submit(e) {
    e.preventDefault();
    const preview = e.nativeEvent.submitter?.value !== "save";
    execute(async () => {
      const files = draft.files
        .split(/\r?\n/)
        .map((s) => s.trim())
        .filter(Boolean);
      if (!files.length) throw Error("Informe pelo menos um caminho.");
      const pr = {
        number: Number(draft.number),
        files,
        ci: results(draft, "ci"),
        manual: results(draft, "manual"),
        note: draft.note?.trim() || null,
        github: draft.github,
      };
      const data = await evaluate(name, pr, preview);
      if (preview) {
        setReviewedVersion(repo.version);
        setReport({ data, pr });
      }
    });
  }
  return (
    <div className="grid xl:grid-cols-[minmax(0,1.5fr)_minmax(0,1fr)] gap-5 items-start">
      <form className="panel grid gap-5" onSubmit={submit}>
        {changedVersion && (
          <p className="text-amber-200" role="alert">
            As regras passaram de v{reviewedVersion} para v{repo.version}. Faça
            uma nova prévia antes de registrar.
          </p>
        )}
        <div className="grid sm:grid-cols-[1fr_8rem] gap-3">
          <label>
            Repositório
            <select
              value={name}
              onChange={(e) => {
                if (
                  (draft.files ||
                    draft.note ||
                    draft.number ||
                    draft.ci.length ||
                    draft.manual.length) &&
                  !confirm("Trocar de repositório e limpar o formulário?")
                )
                  return;
                changed();
                setReport(null);
                setReviewedVersion(
                  repos.find((r) => r.name === e.target.value)?.version,
                );
                setName(e.target.value);
                setDraft(draftFrom());
              }}
            >
              {repos.map((r) => (
                <option key={r.name}>{r.name}</option>
              ))}
            </select>
          </label>
          <label>
            Número do PR
            <input
              required
              type="number"
              readOnly={!!draft.github}
              min="1"
              max="2147483647"
              value={draft.number}
              onChange={(e) => change("number", e.target.value)}
            />
          </label>
        </div>
        <GitHubImport
          key={name}
          project={repo.github}
          {...{ name, csrf, draft, execute }}
          replace={(pr, preserveManual = false) => {
            changed();
            setReport(null);
            if (!pr) {
              setDraft({ ...draft, github: undefined });
              return;
            }
            const next = draftFrom(pr);
            if (preserveManual) {
              next.manual = draft.manual;
              next.manualEnabled = draft.manualEnabled;
              next.note = draft.note;
            }
            setDraft(next);
          }}
        />
        <label>
          Arquivos alterados, um por linha
          <textarea
            readOnly={!!draft.github}
            required
            rows={4}
            placeholder="src/auth/permissions.ts"
            value={draft.files}
            onChange={(e) => change("files", e.target.value)}
          />
        </label>
        {Object.entries(sources).map(([key, title]) =>
          key === "ci" && draft.github ? (
            <div key={key} className="grid gap-2 wrap-anywhere">
              <h2>Checks do GitHub</h2>
              {!draft.ciEnabled ? (
                <p className="text-amber-300">
                  Fonte indisponível. Verifique o acesso a Checks e tente
                  novamente.
                </p>
              ) : draft.ci.length === 0 ? (
                <p className="muted">Nenhum resultado conclusivo.</p>
              ) : (
                draft.ci.map((r) => (
                  <div key={r.check} className="flex justify-between gap-3">
                    <span>{r.check}</span>
                    <span>{r.outcome === "PASSED" ? "Passou" : "Falhou"}</span>
                  </div>
                ))
              )}
            </div>
          ) : (
            <div className="grid gap-3 min-w-0" key={key}>
              <div className="flex flex-wrap justify-between gap-2 items-center">
                <h2>{title}</h2>
                <label className="flex gap-2">
                  <input
                    type="checkbox"
                    checked={draft[key + "Enabled"]}
                    onChange={(e) => change(key + "Enabled", e.target.checked)}
                  />
                  Disponível
                </label>
              </div>
              {key === "manual" && draft.manualEnabled && (
                <p className="muted">
                  Para dispensar um teste, escolha “Não se aplica” e justifique.
                  A dispensa fica no histórico e não conta como aprovação.
                </p>
              )}
              {draft[key + "Enabled"] && (
                <Fields
                  items={draft[key]}
                  update={(v) => change(key, v)}
                  listId={key}
                  checks={[
                    ...new Set(
                      repo.rules
                        .filter((r) => r.source.toLowerCase() === key)
                        .map((r) => r.check),
                    ),
                  ]}
                />
              )}
            </div>
          ),
        )}
        <label>
          Nota da revisão (opcional)
          <textarea
            rows={3}
            maxLength={2000}
            placeholder="O que foi testado? Há algo a acompanhar?"
            value={draft.note ?? ""}
            onChange={(e) => change("note", e.target.value)}
          />
        </label>
        <div className="flex flex-wrap gap-3">
          <button className="btn" value="preview">
            Prévia
          </button>
          <button className="primary" value="save" disabled={changedVersion}>
            Registrar avaliação
          </button>
        </div>
      </form>
      <aside className="grid gap-4 min-w-0">
        {report && !changedVersion && (
          <>
            <p ref={previewRef} className="text-amber-300" role="status">
              Prévia sem gravação · v{repo.version}
              {draft.github && " · O GitHub será consultado ao registrar."}
            </p>
            <Report
              report={report.data}
              pr={report.pr}
              addManual={(check) =>
                change("manual", [
                  ...draft.manual,
                  { check, outcome: "", reference: "" },
                ])
              }
            />
          </>
        )}
        <section className="panel wrap-anywhere">
          <h2>
            Regras de {name} · v{repo.version}
          </h2>
          {repo.rules.map((r, i) => (
            <div key={i} className="mt-4 wrap-anywhere">
              <p>
                {r.check} · {r.source}
              </p>
              <code className="muted">{r.pattern}</code>
            </div>
          ))}
          <button className="btn mt-5" onClick={() => go(4, { repo })}>
            Editar regras
          </button>
        </section>
      </aside>
    </div>
  );
}

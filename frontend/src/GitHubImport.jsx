import { useRef, useState } from "react";
import { Download, ExternalLink, RefreshCw } from "lucide-react";
import { api } from "./api";
import { sameRevision } from "./review.mjs";

export function Origin({ pr }) {
  const { repository, sha, title, unresolved, baseSha } = pr.github;
  return (
    <div className="grid gap-2 rounded-lg bg-zinc-950 p-4 wrap-anywhere">
      <a
        className="text-teal-300 hover:underline"
        href={"https://github.com/" + repository + "/pull/" + pr.number}
        target="_blank"
        rel="noreferrer"
      >
        {repository} #{pr.number} <ExternalLink className="inline" size={14} />
      </a>
      <b>{title}</b>
      <a
        className="muted hover:underline"
        href={"https://github.com/" + repository + "/commit/" + sha}
        target="_blank"
        rel="noreferrer"
      >
        Commit <code>{sha.slice(0, 12)}</code>
      </a>
      {baseSha && (
        <span className="muted">
          Base <code>{baseSha.slice(0, 12)}</code>
        </span>
      )}
      {unresolved.length > 0 && (
        <p className="text-amber-300">
          Sem resultado conclusivo · {unresolved.join(", ")}
        </p>
      )}
    </div>
  );
}

export default function GitHubImport({
  csrf,
  execute,
  draft,
  replace,
  name,
  project,
}) {
  const url = useRef(null);
  const [list, setList] = useState(null);
  const [filter, setFilter] = useState("");
  const [notice, setNotice] = useState("");
  function browse(page) {
    execute(async () => {
      const rows = await api("github/pulls", csrf, {
        repository: project,
        page,
      });
      setFilter("");
      setList({ page, rows });
    });
  }
  function load(link = url.current.value.trim(), refresh = false) {
    if (!link) {
      url.current.focus();
      return;
    }
    setNotice("");
    execute(async () => {
      if (
        project &&
        !link
          .toLowerCase()
          .startsWith("https://github.com/" + project.toLowerCase() + "/pull/")
      )
        throw Error("Escolha um PR de " + project + ".");
      const pr = await api("github/import", csrf, { url: link });
      const preserve = sameRevision(draft, pr);
      const hasDraft =
        draft.number ||
        draft.files ||
        draft.note ||
        draft.ci.length ||
        draft.manual.length;
      if (
        !preserve &&
        hasDraft &&
        !confirm(
          refresh
            ? "A revisão mudou ou a base anterior é desconhecida. Carregar a nova revisão e limpar os testes manuais e a nota?"
            : "Substituir os arquivos, as evidências e a nota do rascunho?",
        )
      )
        return;
      setList(null);
      url.current.value = link;
      replace(pr, preserve);
      if (preserve)
        setNotice("Checks atualizados. Testes manuais e nota preservados.");
      else if (refresh)
        setNotice(
          "Nova revisão carregada. Confira os arquivos e refaça os testes manuais.",
        );
    });
  }
  return (
    <div
      className="grid gap-3 border-y border-zinc-800 py-4"
      onKeyDown={(e) => {
        if (e.key === "Enter" && e.target.tagName === "INPUT") {
          e.preventDefault();
          if (e.target === url.current) load();
        }
      }}
    >
      <h2>Importar do GitHub</h2>
      {project ? (
        <div className="grid gap-3 min-w-0">
          <div className="flex items-center justify-between flex-wrap gap-2">
            <span className="text-teal-300 wrap-anywhere">{project}</span>
            <button className="btn" type="button" onClick={() => browse(1)}>
              {list ? "Atualizar lista" : "Listar PRs abertos"}
            </button>
          </div>
          {list && (
            <>
              <input
                placeholder="Filtrar esta página"
                aria-label="Filtrar PRs por título, número, autor ou branch"
                value={filter}
                onChange={(e) => setFilter(e.target.value)}
              />
              <div className="max-h-80 overflow-y-auto divide-y divide-zinc-800">
                {list.rows
                  .filter((r) =>
                    [r.title, "#" + r.number, r.author, r.branch]
                      .join(" ")
                      .toLowerCase()
                      .includes(filter.toLowerCase()),
                  )
                  .map((r) => (
                    <button
                      type="button"
                      key={r.number}
                      className="grid gap-1 w-full p-3 text-left hover:bg-zinc-800 wrap-anywhere"
                      onClick={() =>
                        load(
                          "https://github.com/" + project + "/pull/" + r.number,
                        )
                      }
                    >
                      <span>
                        <b className="text-teal-300">#{r.number}</b> {r.title}
                      </span>
                      <span className="muted">
                        {r.draft ? "Rascunho · " : ""}@{r.author} · {r.branch}
                      </span>
                    </button>
                  ))}
                <p className="hidden only:block muted p-2">
                  Nenhum PR encontrado nesta página.
                </p>
              </div>
              <div className="flex justify-between gap-2 flex-wrap items-center">
                <button
                  className="btn"
                  type="button"
                  disabled={list.page === 1}
                  onClick={() => browse(list.page - 1)}
                >
                  Anterior
                </button>
                Página {list.page}
                <button
                  className="btn"
                  type="button"
                  disabled={list.rows.length < 10}
                  onClick={() => browse(list.page + 1)}
                >
                  Próxima
                </button>
              </div>
              <p className="muted">
                Selecione um PR para importar ou cole a URL abaixo.
              </p>
            </>
          )}
        </div>
      ) : (
        <p className="muted wrap-anywhere">
          Para listar PRs de {name}, informe o projeto do GitHub em Editar
          regras.
        </p>
      )}
      <label>
        URL do pull request
        <input
          ref={url}
          autoComplete="off"
          placeholder="https://github.com/org/repo/pull/42"
        />
      </label>
      <p className="muted">
        Para acessar um projeto privado, conecte sua conta na seção GitHub.
      </p>
      <button
        className="btn justify-self-start"
        type="button"
        onClick={() => load()}
      >
        <Download size={16} />
        Importar PR
      </button>
      {draft.github && (
        <>
          <Origin pr={draft} />
          {notice && (
            <p role="status" className="text-teal-200">
              {notice}
            </p>
          )}
          <p className="muted">
            Ao registrar, o servidor confere a revisão, os arquivos e os checks
            no GitHub. Renomeações incluem o caminho anterior.
          </p>
          <div className="flex flex-wrap gap-2">
            <button
              className="btn"
              type="button"
              onClick={() =>
                load(
                  "https://github.com/" +
                    draft.github.repository +
                    "/pull/" +
                    draft.number,
                  true,
                )
              }
            >
              <RefreshCw size={16} />
              Atualizar PR
            </button>
            <button
              className="btn justify-self-start"
              type="button"
              onClick={() => {
                if (
                  confirm(
                    "Remover a origem e editar os dados como uma avaliação manual?",
                  )
                )
                  replace(null);
              }}
            >
              Desvincular e editar
            </button>
          </div>
        </>
      )}
    </div>
  );
}

import { useEffect, useState } from "react";
import { ExternalLink, Link2, Unlink } from "lucide-react";
import { api } from "./api";

export default function GitHubConnection({ csrf, execute, go }) {
  const [info, setInfo] = useState(null);
  const [message, setMessage] = useState(
    () =>
      ({
        connected: "Autorização concluída.",
        failed: "Não foi possível concluir a autorização. Tente novamente.",
        cancelled: "Autorização cancelada.",
      })[new URLSearchParams(location.search).get("github")] || "",
  );
  async function refresh() {
    setInfo(await api("github/oauth"));
  }
  useEffect(() => {
    if (location.search.includes("github="))
      window.history.replaceState(null, "", location.pathname);
    execute(refresh);
  }, []);
  function connect() {
    execute(async () => {
      const { url } = await api("github/oauth", csrf, {
        origin: location.origin,
      });
      window.location.assign(url);
    });
  }
  function disconnect() {
    if (
      !confirm(
        "Desconectar esta conta do ReleaseBoard? Os registros existentes serão preservados.",
      )
    )
      return;
    execute(async () => {
      await api("github/oauth", csrf, undefined, "DELETE");
      await refresh();
      setMessage(
        "Credenciais removidas deste servidor. Para revogar também a autorização no GitHub, abra as configurações abaixo.",
      );
    });
  }
  if (!info)
    return (
      <button className="btn" onClick={() => execute(refresh)}>
        Consultar conexão
      </button>
    );
  return (
    <div className="grid max-w-3xl gap-5">
      {message && <p role="status">{message}</p>}
      <section className="panel grid gap-4">
        <h2>
          {info.login ? "Conta vinculada · @" + info.login : "Conectar GitHub"}
        </h2>
        <p className="muted">
          Liste PRs e importe arquivos e checks dos repositórios autorizados. O
          ReleaseBoard usa acesso de leitura e renova a sessão do GitHub quando
          necessário.
        </p>
        {info.configured ? (
          <>
            <div className="flex flex-wrap gap-3">
              <a
                className="btn"
                href={
                  "https://github.com/apps/" + info.slug + "/installations/new"
                }
                target="_blank"
                rel="noreferrer"
              >
                Instalar e escolher repositórios <ExternalLink size={15} />
              </a>
              <button className="primary" onClick={connect}>
                <Link2 size={16} />
                {info.login ? "Reconectar" : "Autorizar no GitHub"}
              </button>
            </div>
            <p className="muted">
              Na primeira conexão, instale a aplicação na conta que possui os
              repositórios. Depois, autorize o acesso com seu usuário GitHub.
            </p>
          </>
        ) : (
          <>
            <h3 className="font-semibold">Configuração inicial do servidor</h3>
            <p>
              Na raiz do projeto, execute o comando abaixo e abra o endereço
              exibido no terminal. Confirme a criação da aplicação privada no
              GitHub.
            </p>
            <code className="bg-zinc-950 rounded-lg p-3">
              node backend/github-setup.mjs
            </code>
            <button
              className="btn justify-self-start"
              onClick={() => execute(refresh)}
            >
              Verificar configuração
            </button>
          </>
        )}
        {info.login && (
          <div className="flex flex-wrap gap-3">
            <button className="btn" onClick={() => go(1)}>
              Abrir repositórios
            </button>
            <button className="btn" onClick={disconnect}>
              <Unlink size={15} />
              Desconectar
            </button>
          </div>
        )}
      </section>
      <a
        className="text-teal-300 hover:underline"
        href="https://github.com/settings/apps/authorizations"
        target="_blank"
        rel="noreferrer"
      >
        Gerenciar autorizações no GitHub ↗
      </a>
    </div>
  );
}

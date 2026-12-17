import { useEffect, useState } from "react";
import {
  GitPullRequest,
  CircleCheck,
  CircleDashed,
  ArrowRight,
} from "lucide-react";
import Brand from "./Brand";
import { api } from "./api";
import Workspace from "./Workspace";

function Access({ busy, submit, error }) {
  const [signup, setSignup] = useState(false);
  return (
    <main className="min-h-dvh grid lg:grid-cols-2">
      <aside className="hidden lg:flex flex-col justify-center bg-zinc-900 border-r border-zinc-800 p-12 xl:p-24">
        <Brand />
        <h1 className="mt-16 max-w-lg text-4xl xl:text-5xl leading-tight">
          Quais testes ainda faltam neste PR?
        </h1>
        <p className="mt-5 text-zinc-400 text-base leading-7 max-w-md">
          Compare os arquivos alterados com as regras da equipe e veja quais
          verificações precisam de evidência.
        </p>
        <div className="mt-12 rounded-xl bg-zinc-950 p-6 max-w-lg">
          <div className="flex items-center gap-3 mb-5">
            <GitPullRequest size={18} /> demo / PR #42{" "}
            <span className="ml-auto muted">Exemplo</span>
          </div>
          <code className="text-zinc-400">src/auth/permissions.ts</code>
          <div className="flex gap-3 mt-5 items-center border-t border-zinc-800 pt-4">
            <CircleCheck size={17} className="text-teal-300" />
            auth<span className="ml-auto text-teal-300">Passou</span>
          </div>
          <div className="flex gap-3 mt-4 items-center">
            <CircleDashed size={17} className="text-amber-300" />
            guest-login
            <span className="ml-auto text-amber-300">Sem registro</span>
          </div>
        </div>
      </aside>
      <div className="flex flex-col justify-center mx-auto w-full max-w-md p-6">
        <div className="lg:hidden mb-12">
          <Brand />
        </div>
        <h1 className="text-3xl">
          {signup ? "Criar conta" : "Entrar no ReleaseBoard"}
        </h1>
        <p className="muted mt-3">
          {signup
            ? "Conta local neste servidor."
            : "Acesse seus repositórios e avaliações."}
        </p>
        <form
          className="grid gap-5 my-8"
          onSubmit={(e) => {
            e.preventDefault();
            submit(
              signup ? "register" : "login",
              new URLSearchParams(new FormData(e.currentTarget)),
            );
          }}
        >
          <label>
            Usuário
            <input
              name="username"
              required
              autoComplete="username"
              pattern="[a-zA-Z0-9_\-]{3,32}"
              placeholder="Seu usuário"
            />
          </label>
          {signup && (
            <small>
              3 a 32 caracteres. Use letras sem acento, números, hífen ou
              sublinhado.
            </small>
          )}
          <label>
            Senha
            <input
              name="password"
              type="password"
              required
              minLength={10}
              autoComplete={signup ? "new-password" : "current-password"}
              placeholder="Mínimo de 10 caracteres"
            />
          </label>
          {error && (
            <p role="alert" className="text-rose-300">
              {error}
            </p>
          )}
          <button className="primary" disabled={busy}>
            {signup ? "Criar conta e entrar" : "Entrar"}
            <ArrowRight size={17} />
          </button>
        </form>
        <button
          disabled={busy}
          className="text-teal-300 self-center hover:underline"
          onClick={() => setSignup(!signup)}
        >
          {signup ? "Já tenho conta" : "Criar conta"}
        </button>
      </div>
    </main>
  );
}

export default function App() {
  const [session, setSession] = useState();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function authenticate(action, data) {
    setBusy(true);
    setError("");
    try {
      if (action === "register") await api("register", session.csrf, data);
      if (action)
        await api(action === "logout" ? "logout" : "login", session.csrf, data);
      setSession(await api("session"));
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }
  useEffect(() => {
    authenticate();
  }, []);
  if (!session)
    return (
      <main className="p-10">
        {busy ? (
          "Conectando…"
        ) : (
          <button className="btn" onClick={() => authenticate()}>
            Tentar novamente
          </button>
        )}
      </main>
    );
  if (!session.username)
    return <Access busy={busy} submit={authenticate} error={error} />;
  return (
    <>
      {error && (
        <p role="alert" className="text-rose-300 p-4">
          {error}
        </p>
      )}
      <Workspace session={session} logout={() => authenticate("logout")} />
    </>
  );
}

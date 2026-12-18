import { lazy, Suspense, useEffect, useState } from "react";
import {
  GitPullRequest,
  CircleCheck,
  CircleDashed,
  ArrowRight,
  Eye,
  EyeOff,
} from "lucide-react";
import Brand from "./Brand";
import { api } from "./api";
const Workspace = lazy(() => import("./Workspace"));

const inputClasses =
  "rounded border-[#47524a] bg-[#1d2420] p-3 text-base min-[800.01px]:text-sm";

function PasswordField({ label, name, ...props }) {
  const [visible, setVisible] = useState(false);
  const Icon = visible ? EyeOff : Eye;
  const action = visible ? "Ocultar" : "Mostrar";
  return (
    <div className="grid gap-2">
      <label htmlFor={name}>{label}</label>
      <div className="relative">
        <input
          {...props}
          required
          id={name}
          name={name}
          type={visible ? "text" : "password"}
          className={inputClasses + " pr-12 [&::-ms-reveal]:hidden"}
        />
        <button
          type="button"
          aria-label={
            action +
            (name === "confirmation" ? " confirmação da senha" : " senha")
          }
          className="absolute inset-y-0 right-0 grid w-11 place-items-center rounded text-zinc-400 hover:text-teal-300"
          onClick={() => setVisible(!visible)}
        >
          <Icon size={18} aria-hidden="true" />
        </button>
      </div>
    </div>
  );
}

function Access({ busy, submit, error, clearError }) {
  const [signup, setSignup] = useState(false);

  const [created, setCreated] = useState(false);
  return (
    <main className="grid min-h-dvh bg-[#181d1b] p-[clamp(8px,1.2vw,20px)] font-['Segoe_UI',sans-serif] text-[#f2f5ef]">
      <div className="grid grid-cols-1 min-[800.01px]:grid-cols-2 bg-[#101512]">
        <div className="w-full max-w-[620px] place-self-center px-[clamp(18px,5vw,40px)] py-8 min-[800.01px]:p-[clamp(32px,4vw,64px)]">
          <div className="mb-[clamp(22px,4vh,40px)] [&>div]:gap-1.5 [&>div]:text-sm [&_svg]:size-[18px]">
            <Brand />
          </div>
          <h1 className="text-[clamp(32px,3vw,48px)] leading-[1.05] tracking-[-0.05em]">
            {signup ? "Crie sua conta." : "Acesse sua conta."}
          </h1>
          <p className="mt-3 text-[#bac6bd]">
            {signup
              ? "Cadastre seu usuário neste servidor."
              : "Entre para revisar seus pull requests."}
          </p>{" "}
          <form
            className="grid gap-5 my-8"
            aria-busy={busy}
            onInput={(event) => {
              clearError();
              event.currentTarget.elements.password.setCustomValidity("");
              event.currentTarget.elements.confirmation?.setCustomValidity("");
            }}
            onSubmit={(e) => {
              e.preventDefault();
              const { username, password, confirmation } =
                e.currentTarget.elements;
              if (
                signup &&
                (!password.value.trim() ||
                  new TextEncoder().encode(password.value).length > 72)
              ) {
                password.setCustomValidity(
                  "Use até 72 bytes e inclua algum caractere além de espaços.",
                );
                password.reportValidity();
                return;
              }
              if (signup && confirmation.value !== password.value) {
                confirmation.setCustomValidity("As senhas precisam coincidir.");
                confirmation.reportValidity();
                return;
              }
              submit(
                signup ? "register" : "login",
                new URLSearchParams({
                  username: username.value,
                  password: password.value,
                }),
                () => {
                  setCreated(true);
                  setSignup(false);
                },
              );
            }}
          >
            <label>
              Usuário
              <input
                className={inputClasses}
                name="username"
                required
                autoComplete="username"
                autoCapitalize="none"
                spellCheck={false}
                aria-describedby={signup ? "username-help" : undefined}
                pattern="[a-zA-Z0-9_\-]{3,32}"
                placeholder="Seu usuário"
              />
            </label>
            {signup && (
              <small id="username-help">
                3 a 32 caracteres. Use letras sem acento, números, hífen ou
                sublinhado.
              </small>
            )}
            <PasswordField
              label="Senha"
              name="password"
              key={signup ? "new" : "current"}
              minLength={signup ? 10 : undefined}
              autoComplete={signup ? "new-password" : "current-password"}
              placeholder={signup ? "Mínimo de 10 caracteres" : "Sua senha"}
            />
            {signup && (
              <PasswordField
                label="Confirme a senha"
                name="confirmation"
                autoComplete="new-password"
              />
            )}
            {created && <p role="status">Conta criada. Você já pode entrar.</p>}
            {error && (
              <p role="alert" className="text-rose-300">
                {error}
              </p>
            )}
            <button
              className="primary justify-between rounded bg-[#99e6c5] px-4 py-[13px] hover:bg-[#b6f3d9]"
              disabled={busy}
            >
              {busy ? "Aguarde…" : signup ? "Criar conta e entrar" : "Entrar"}
              <ArrowRight size={17} />
            </button>
          </form>
          <button
            disabled={busy}
            className="border-b border-current text-teal-300 self-center hover:underline"
            onClick={() => {
              clearError();
              setCreated(false);

              setSignup(!signup);
            }}
          >
            {signup ? "Já tenho conta" : "Criar conta"}
          </button>
        </div>
        <aside
          className="hidden min-[800.01px]:grid min-w-0 grid-rows-[auto_1fr] gap-5 bg-[#a8c6af] p-[clamp(22px,3vw,48px)] text-[#172f24]"
          aria-label="Revisão de pull request"
        >
          <div className="flex items-center gap-2.5 font-semibold">
            <GitPullRequest size={18} /> Revisão de pull request
          </div>
          <div className="relative isolate my-7 w-[84%] max-w-[360px] -rotate-6 place-self-center">
            <span
              aria-hidden="true"
              className="absolute inset-0 -z-2 rotate-[13deg] border border-[#345344] bg-[#769982]"
            />
            <span
              aria-hidden="true"
              className="absolute inset-0 -z-1 rotate-[7deg] border border-[#345344] bg-[#b6d9be]"
            />
            <div className="border border-[#345344] bg-[#eef3e5] p-[clamp(16px,2.7vw,40px)]">
              <div className="font-[Georgia,serif] text-[clamp(42px,4.4vw,74px)] leading-none font-medium tracking-[-0.065em]">
                PR #42
              </div>
              <code className="mt-3 mb-8 block text-xs wrap-anywhere">
                src/auth/permissions.ts
              </code>
              <div className="flex items-center gap-1.5 border-t border-[#b4c5b6] py-3 text-[13px]">
                <CircleCheck size={17} /> auth{" "}
                <strong className="ml-auto text-xs">Passou</strong>
              </div>
              <div className="flex items-center gap-1.5 border-t border-[#b4c5b6] py-3 text-[13px]">
                <CircleDashed size={17} /> guest-login{" "}
                <strong className="ml-auto text-xs">Sem registro</strong>
              </div>
            </div>
          </div>
        </aside>
      </div>{" "}
    </main>
  );
}

export default function App() {
  const [session, setSession] = useState();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function authenticate(action, data, onRegistered) {
    setBusy(true);
    setError("");
    try {
      if (action === "register") {
        await api("register", session.csrf, data);
        onRegistered();
      }
      if (action)
        await api(action === "logout" ? "logout" : "login", session.csrf, data);
      if (action) setSession(undefined);
      setSession(await api("session"));
    } catch (e) {
      setError(
        e instanceof TypeError
          ? "Não foi possível conectar ao servidor. Tente novamente."
          : e.message,
      );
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
        {error && <p role="alert">{error}</p>}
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
    return (
      <Access
        busy={busy}
        submit={authenticate}
        error={error}
        clearError={() => setError("")}
      />
    );
  return (
    <>
      {error && (
        <p role="alert" className="text-rose-300 p-4">
          {error}
        </p>
      )}
      <Suspense
        fallback={
          <p role="status" className="p-10">
            Carregando repositórios…
          </p>
        }
      >
        <Workspace session={session} logout={() => authenticate("logout")} />
      </Suspense>
    </>
  );
}

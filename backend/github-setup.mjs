import http from "node:http";
import { randomBytes } from "node:crypto";
import { existsSync, mkdirSync, writeFileSync } from "node:fs";

const directory = new URL("./data/", import.meta.url);
const file = new URL("github.properties", directory);
if (existsSync(file))
  throw Error("GitHub App já configurada. Abra o ReleaseBoard.");
const host = "127.0.0.1:18765";
const base = "http://" + host;
const state = randomBytes(32).toString("hex");
const setup = "/" + randomBytes(24).toString("hex");
const manifest = {
  name: "ReleaseBoard-" + randomBytes(5).toString("hex"),
  url: "http://127.0.0.1:8080/",
  redirect_url: base + "/callback",
  callback_urls: ["127.0.0.1", "localhost"].map(
    (h) => "http://" + h + ":8080/api/github/oauth/callback",
  ),
  public: false,
  hook_attributes: { active: false },
  default_permissions: {
    pull_requests: "read",
    checks: "read",
    metadata: "read",
  },
};
let pending = false;
const server = http.createServer(async (req, res) => {
  res.setHeader("Cache-Control", "no-store");
  res.setHeader("Referrer-Policy", "no-referrer");
  res.setHeader(
    "Content-Security-Policy",
    "default-src 'none'; frame-ancestors 'none'; form-action https://github.com",
  );
  res.setHeader("Content-Type", "text/html; charset=utf-8");
  if (req.method !== "GET" || req.headers.host !== host)
    return res.writeHead(403).end();
  const url = new URL(req.url, base);
  if (url.pathname === setup)
    return res.end(`<!doctype html><html lang="pt-BR"><title>ReleaseBoard · GitHub</title>
    <h1>Configurar GitHub App</h1>
    <p>Crie uma aplicação privada na sua conta para ler pull requests, metadados e checks. Depois escolha os repositórios durante a instalação.</p>
    <form action="https://github.com/settings/apps/new?state=${state}" method="post">
    <input type="hidden" name="manifest" value='${JSON.stringify(manifest)}'>
    <button>Continuar no GitHub</button></form></html>`);
  const code = url.searchParams.get("code");
  if (
    url.pathname !== "/callback" ||
    url.searchParams.get("state") !== state ||
    !code ||
    pending
  )
    return res.writeHead(400).end("Solicitação inválida ou expirada.");
  pending = true;
  try {
    if (!/^[a-zA-Z0-9_-]+$/.test(code)) throw Error();
    const response = await fetch(
      "https://api.github.com/app-manifests/" + code + "/conversions",
      {
        method: "POST",
        redirect: "error",
        headers: {
          Accept: "application/vnd.github+json",
          "User-Agent": "ReleaseBoard",
        },
        signal: AbortSignal.timeout(15000),
      },
    );
    if (!response.ok) throw Error();
    const { client_id, client_secret, slug } = await response.json();
    if (
      ![client_id, client_secret, slug].every(
        (v) => typeof v === "string" && /^[a-zA-Z0-9_.-]+$/.test(v),
      )
    )
      throw Error();
    mkdirSync(directory, { recursive: true, mode: 0o700 });
    writeFileSync(
      file,
      [
        "client=" + client_id,
        "secret=" + client_secret,
        "slug=" + slug,
        "key=" + randomBytes(32).toString("base64"),
      ].join("\n"),
      { flag: "wx", mode: 0o600 },
    );
    res.end(
      `<h1>GitHub App criada</h1><p><a target="_blank" rel="noreferrer" href="https://github.com/apps/${slug}/installations/new">1. Instalar e escolher repositórios</a></p><p><a href="http://127.0.0.1:8080/">2. Abrir ReleaseBoard e clicar em Conectar GitHub</a></p>`,
    );
    server.close();
  } catch {
    pending = false;
    res
      .writeHead(502)
      .end(
        "Não foi possível concluir o registro. Confira suas GitHub Apps antes de tentar novamente.",
      );
  }
});
server.listen(18765, "127.0.0.1", () => console.log(base + setup));
setTimeout(() => server.close(), 30 * 60 * 1000).unref();

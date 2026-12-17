export async function api(path, csrf, data, method = "POST") {
  const form = data instanceof URLSearchParams;
  const res = await fetch(
    "/api/" + path,
    csrf
      ? {
          method,
          headers: {
            "X-CSRF-TOKEN": csrf,
            "Content-Type": form
              ? "application/x-www-form-urlencoded"
              : "application/json",
          },
          body: form ? data : JSON.stringify(data),
        }
      : {},
  );
  if (!res.ok) {
    const reason = {
      400:
        path === "register"
          ? "Confira o usuário e a senha (máximo de 72 bytes)."
          : "Confira os caminhos, padrões e regras duplicadas.",
      401:
        path === "login"
          ? "Usuário ou senha incorretos."
          : "Sessão encerrada. Recarregue a página.",
      403: "Sessão expirada. Recarregue a página para entrar novamente.",
      404: "Nenhuma regra salva para esse repositório.",
      409: "Esse nome de usuário já está em uso.",
    };
    throw Error(reason[res.status] || "Erro ao processar a solicitação.");
  }
  return res.status === 204 ? null : res.json();
}

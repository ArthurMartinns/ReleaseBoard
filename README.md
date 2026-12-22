# ReleaseBoard

O ReleaseBoard mostra quais testes ainda faltam em um pull request.

Por exemplo, sua equipe pode combinar que toda mudança em `src/auth/` exige um teste automático e uma conferência manual do login de convidado. Se só o teste automático passou, o PR continua pendente até alguém registrar o que aconteceu no teste manual.

## Como rodar

Você vai precisar do JDK 21, Maven 3.9, Node.js 22.12 ou mais recente e PostgreSQL 18.

No Windows, abra o PowerShell na raiz do projeto e rode os comandos abaixo.

```powershell
cd backend
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\postgres.ps1
mvn spring-boot:run
```

O Maven também compila a interface em React. Quando o servidor iniciar, abra [127.0.0.1:8080](http://127.0.0.1:8080/) e crie sua conta.

## Experimente com um PR de exemplo

Você pode fazer esse teste sem conectar o GitHub.

1. Em **Novo repositório**, clique em **Usar regras de exemplo** e depois em **Salvar regras**.
2. Em **Avaliar PR**, informe o número `42` e o arquivo `src/auth/permissions.ts`.
3. Em **Integração contínua**, adicione a verificação `auth`, escolha **Passou** e use `local/run/7` como referência.
4. Clique em **Prévia**.

Você vai ver que o teste manual `guest-login` ficou pendente. É a regra de `src/auth/**` que exige esse teste. Clique em **Preencher teste manual** para registrar o resultado ou justificar por que ele não se aplica a essa mudança.

Tente incluir `README.md` em outra linha e abra a prévia de novo. O aviso **1 arquivo sem regra** mostra o que ficou de fora das verificações.

Depois de registrar a avaliação, experimente editar uma regra. Em **Repositórios → Versões**, você pode comparar o que mudou. O relatório salvo continua mostrando as regras usadas naquele dia.

## Usando com o GitHub

Em **Repositórios → Editar regras**, preencha **Projeto no GitHub** com o nome do projeto, por exemplo `github/docs`. Depois abra **Pull requests** e escolha um PR para avaliar.

A lista se atualiza a cada cinco minutos enquanto a tela está aberta e visível. Se houver um novo commit ou uma mudança nos checks, o painel sinaliza que a avaliação precisa ser revista.

Quando o GitHub confirma que um PR avaliado foi fechado ou integrado, ele vai para **Encerrados**. O relatório continua no histórico.

Para acessar repositórios privados, [configure a GitHub App](docs/guia-tecnico.md#github-app-e-oauth-local).

Para monitorar PRs com a aba fechada ou publicar resultados no GitHub, veja [Webhooks e GitHub Checks](docs/webhooks.md). Ambos começam desligados.

## Desenvolvimento

O backend usa Java e Spring Boot. A interface usa React, Vite e Tailwind CSS. Para rodar os testes das duas partes e gerar o JAR, execute `mvn verify` em `backend/`.

O [guia técnico](docs/guia-tecnico.md) reúne as instruções para usar Docker, configurar o banco e chamar a API. As decisões do projeto e os próximos passos estão em [Estado atual](docs/estado-atual.md).

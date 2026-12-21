# Guia técnico do ReleaseBoard

## Executar localmente

Use JDK 21, Maven 3.9, Node.js 22.12+ com npm e PostgreSQL 18. No Windows, com os binários do PostgreSQL instalados, execute no PowerShell a partir da raiz

```powershell
cd backend
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\postgres.ps1
mvn spring-boot:run
```

O script inicia o banco em 127.0.0.1:55432 e pode ser repetido após reiniciar o computador. Ele usa uma instância própria em `backend/data/pg18` e gera credenciais em `backend/data/pg-admin.key` e `backend/data/postgres.properties`. Mantenha esses arquivos privados e fora do Git. Não remova a pasta `data`. Para parar, encerre primeiro o backend e execute o mesmo script com `-Stop`.

A aplicação atende em http://127.0.0.1:8080/. Execute uma única instância do backend nessa porta. O Flyway aplica as versões em `backend/src/main/resources/db/migration` e o Hibernate valida o esquema. H2 está restrito ao classpath de teste e importação.

### Docker ou servidor externo

Como alternativa ao script, com o Docker ativo, defina `DB_PASSWORD` no ambiente e rode `docker compose up -d --wait` na raiz. Inicie o Maven no mesmo ambiente, a partir de `backend/`. O volume do Compose é independente do banco do script. As duas opções usam a mesma porta. Para outro servidor, configure `DB_URL`, `DB_USER` e `DB_PASSWORD` apontando a um banco exclusivo vazio ou gerenciado pelas migrations do ReleaseBoard.

### Importação única do H2 local

A instalação migrada já contém os dados no PostgreSQL. O original e sua cópia ficam em `backend/data/releaseboard.mv.db` e `backend/data/backups/pre-postgres.mv.db`. Eles representam o estado anterior à migração e não recebem novos dados.

Para repetir a importação em uma instalação nova com o script acima, mantenha o backend desligado, use uma cópia do H2 feita com o banco fechado e um destino vazio. Em `backend/`, defina `$env:RB_H2_BACKUP="data/backups/pre-postgres"` sem a extensão e execute `mvn "-Dtest=LegacyImportTest" test`. Ao terminar, execute `Remove-Item Env:RB_H2_BACKUP`. O importador usa as credenciais padrão do H2 antigo, exige tabelas vazias, verifica os registros e ajusta as sequências em uma transação.

## Frontend React

O código está em `frontend/src/`. O arquivo `main.jsx` monta o React, `App.jsx` controla acesso e sessão, `Workspace.jsx` organiza a navegação, `Editors.jsx` contém os formulários e `PullRequests.jsx` reúne a central e o painel. `History.jsx` contém o histórico e os relatórios. O Tailwind 4 é compilado pelo plugin do Vite a partir de `styles.css` e das classes nos componentes.

O Maven instala as dependências e compila o frontend automaticamente. Para desenvolver com atualização instantânea, mantenha o backend ativo e execute em outro terminal, a partir da raiz

```powershell
cd frontend
npm ci
npm run dev
```

Abra o endereço indicado pelo Vite. O proxy de `/api` usa o backend na porta 8080. O comando `npm run build` gera `frontend/dist/`.

## Contas locais

Clique em **Criar conta** no primeiro acesso. Use um nome com 3 a 32 letras ASCII, números, hífens ou sublinhados e senha com pelo menos 10 caracteres e até 72 bytes. O cadastro é aberto no servidor local. As senhas são armazenadas com BCrypt. Use **Sair** para encerrar a sessão.

Cada conta tem regras próprias. Configurações anteriores à autenticação permanecem no banco sem proprietário e não são exibidas. Recrie as regras na conta desejada. Não há recuperação de senha nem compartilhamento entre contas.

## Avaliar no navegador

1. Entre em http://127.0.0.1:8080/ e escolha **Novo repositório**, **Usar regras de exemplo** e **Salvar regras**.
2. Selecione **Avaliar PR**, informe o número 42 e o arquivo `src/auth/permissions.ts`. Adicione uma evidência de integração contínua chamada `auth`, com referência `local/run/7`.
3. Escolha **Prévia** para conferir o resultado sem gravar. **Registrar avaliação** salva os dados enviados, o relatório e a data. Não inclua segredos nas referências.
4. Use **Reavaliar PR**, adicione o teste manual `guest-login` com uma referência e registre novamente. As duas avaliações ficam no histórico. A visão geral considera a última de cada par de repositório e número de PR. Um PR sem regras aplicáveis não conta como aprovado.

### Dispensar um teste manual

Na prévia, clique em **Preencher teste manual** em uma verificação sem registro. Escolha **Não se aplica** e informe uma justificativa de até 2.000 caracteres. A decisão vale para todas as regras manuais com o mesmo nome naquela avaliação. O histórico mostra autor, data e justificativa. Para rever a decisão, reavalie o PR. Ao trocar entre dispensa e execução, informe um novo texto.

Exemplo de campo no PR enviado à API

```json
{"manual":{"guest-login":{"outcome":"NOT_APPLICABLE","reference":"Apenas documentação interna, sem mudança no login."}}}
```

O servidor rejeita dispensas em `ci` e justificativas vazias (400). Cada resumo em `/api/history` inclui `checks` (regras acionadas), `pending` (falhas, ausências e fontes indisponíveis) e `exempted` (dispensas, zero nos registros anteriores à V5). A quantidade de aprovações é `checks - pending - exempted`. Pendências têm prioridade no filtro de estado. Sem pendências, um PR com dispensa fica em **Com dispensas**. Apenas PRs com alguma regra acionada e todas aprovadas ficam em **Aprovado**.

A sessão é obrigatória. O GET em `/api/repositories` lista os repositórios da conta e `/api/repositories/{name}` retorna as regras. O POST em `/api/repositories/{name}/preview` recebe `rules` e `pr` sem salvar. A nota opcional `note` aceita até 2.000 caracteres no PR. Cada revisão guarda o autor, o horário e a nota. A reavaliação inicia com a nota em branco. O GET em `/api/history` lista resumos do mais recente ao mais antigo e `/api/history/{id}` retorna o relatório e a avaliação anterior do mesmo PR, quando houver. A interface destaca mudanças nas exigências, nos resultados e nas referências.

## Versões das regras

Em **Repositórios → Versões**, escolha uma versão e use **Comparar com** para selecionar uma anterior. A comparação destaca regras removidas e adicionadas, mudanças de ordem e o vínculo com o GitHub. Alterar o nome, a fonte ou o padrão de uma verificação aparece como remoção da regra antiga e inclusão da nova.

Cada repositório da conta possui uma sequência própria. A migração V7 copia a configuração existente para a versão 1, sem inventar data ou autor. As avaliações anteriores conservam os resultados e as regras acionadas na época. Nas novas, o detalhe inclui `ruleVersion` com a configuração completa usada, inclusive regras que nenhum arquivo acionou.

- `GET /api/repositories` informa a versão atual no campo `version`. `GET /api/repositories/{name}/versions` devolve a lista da mais recente para a mais antiga, com autor, data, regras e projeto vinculado.
- Para criar, envie `PUT /api/repositories/{name}?expectedVersion=0`. Para alterar, substitua o zero pela versão que serviu de base para a edição. O PUT retorna 204 com `X-Rule-Version`. Salvar sem alterações mantém a versão. Omitir o parâmetro permite criar ou repetir a configuração atual. Uma alteração de configuração existente sem a versão retorna 428.
- O editor envia `?expectedVersion=N` nos POSTs de prévia e registro. A prévia também confere a lista fornecida. Chamadas sem o parâmetro continuam aceitando prévias avulsas e avaliações com a configuração atual. O registro confere a versão de novo após a leitura do GitHub, dentro da transação de gravação.
- Uma versão divergente retorna 409 com `code: RULE_VERSION_CONFLICT`. O rascunho permanece na tela. No editor de regras, compare as mudanças antes de carregar a versão atual. Ao avaliar um PR, refaça a prévia para liberar o registro.

## GitHub App e OAuth local

1. Uma vez por servidor, na raiz do projeto, execute `node backend/github-setup.mjs`. Abra o link privado exibido no terminal em até 30 minutos. Confirme a criação de uma GitHub App privada na sua conta pessoal. Não compartilhe o link.
2. Instale a aplicação nos repositórios desejados. Ela solicita leitura de metadados, pull requests e checks. A aplicação privada destina-se aos repositórios do proprietário. Para uma organização use uma App registrada pelo administrador dessa organização.
3. Entre no ReleaseBoard e abra **GitHub → Autorizar no GitHub**. Volte pelo mesmo navegador e mantenha o host da sessão local. Use localhost ou 127.0.0.1 nas portas 5173 ou 8080. O login do ReleaseBoard continua separado.
4. A conexão fica vinculada ao usuário local. O backend usa a autorização nas listagens e importações e renova credenciais próximas do vencimento sob demanda. Caso o acesso seja revogado ou a renovação expire, use **Reconectar**. Sem conexão, a consulta pública continua disponível.
5. **Desconectar** apaga as credenciais locais. Para remover a autorização também no GitHub, use o link de gerenciamento na mesma tela. A instalação e o histórico de avaliações são independentes.

O assistente salva apenas client ID, segredo OAuth, slug e uma chave aleatória de 32 bytes em `backend/data/github.properties`. Proteja esse arquivo e guarde uma cópia segura separada dos backups PostgreSQL. A perda da chave exige reconectar as contas. Os tokens estão cifrados por AES-GCM na tabela `rb_github_connection`. A chave privada PEM do manifesto não é usada pelo fluxo de usuário.

Para uma GitHub App existente, defina `RB_GITHUB_CLIENT` (client ID), `RB_GITHUB_SECRET`, `RB_GITHUB_SLUG` e `RB_GITHUB_KEY` (32 bytes em Base64). Cadastre os retornos `http://127.0.0.1:8080/api/github/oauth/callback` e `http://localhost:8080/api/github/oauth/callback`. Habilite a expiração dos tokens de usuário. Essas opções de retorno atendem apenas ao desenvolvimento local.

## Acompanhar pull requests

Em **Visão geral**, clique em um indicador para abrir a central **Pull requests** com o filtro correspondente. A fila prioriza falhas, avaliações desatualizadas, pendências, PRs sem avaliação e revisões a conferir. A busca aceita número, título, caminho exibido, autor, branch e nome de verificação pendente. Os totais de CI e de testes manuais mostram aprovações sobre o total de regras acionadas por fonte.

O painel e a central consultam os dados ao abrir e a cada cinco minutos enquanto a aba está visível. Use **Sincronizar** para antecipar a consulta. Cada repositório vinculado contribui inicialmente com os dez PRs abertos mais recentes. **Carregar mais** amplia a consulta daquele projeto em grupos de dez. Cada página e cada consulta de checks usam a cota da conexão GitHub. A sincronização funciona no navegador, sem exigir um servidor público.

O GET autenticado `/api/pull-requests` seleciona a última avaliação de cada par de nome local e número e compara as regras atuais com as acionadas na revisão. O POST `/api/github/monitor` recebe `name`, `project` e `page` e valida o vínculo da conta. Ele compara os SHAs do PR e da base e consulta os checks de CI aplicáveis quando a revisão coincide. Mudanças de resultado ou referência também pedem reavaliação. O histórico permanece como registro da decisão original.

Para cada vínculo, a sincronização consulta individualmente até três PRs avaliados que ficaram fora das páginas carregadas. A prioridade é dos que nunca foram consultados individualmente, depois dos consultados há mais tempo. Cada consulta consome cota do GitHub e pode exigir outra leitura dos checks. O botão **Conferir** permite antecipar a consulta de um PR específico.

O POST `/api/github/monitor/{id}` recebe o **ID da avaliação**, exige sessão e CSRF e verifica o proprietário e o vínculo atual. O servidor lê [o PR no GitHub](https://docs.github.com/en/rest/pulls/pulls#get-a-pull-request). A migração V6 adiciona `github_state` e `github_checked_at` ao registro, sem alterar o relatório original. Só uma resposta explícita de fechamento move o PR para **Encerrados**, como **Fechado** ou **Integrado**. Ele sai das contagens da fila. Se reaparecer na lista de abertos ou uma consulta individual confirmar a reabertura, retorna ao acompanhamento. A sincronização automática pula os já encerrados na consulta individual.

Falta de acesso, inclusive erro 404, não confirma encerramento. **A conferir** sinaliza que a revisão atual ainda não pôde ser confirmada. **Avaliar** importa a revisão do GitHub no editor. **Reavaliar** recupera testes manuais apenas quando projeto, número, revisões e arquivos coincidem. Clique no identificador de um PR avaliado para ler o relatório salvo.

**Arquivos sem regra** filtra PRs com caminhos que nenhuma regra acionada incluiu em `matchedFiles`. O campo `uncovered` em `/api/pull-requests` conta caminhos distintos da avaliação. O painel omite desse indicador revisões desatualizadas, a conferir ou encerradas. A prévia e o detalhe mostram os caminhos. O aviso é informativo e preserva o resultado das verificações exigidas.

No detalhe salvo, abra o aviso e use **Criar regra**. A primeira linha do editor já vem com o caminho exato. Escolha a fonte, informe a verificação e salve. O atalho fica oculto quando a origem importada não corresponde ao vínculo atual, alguma regra já abrange o arquivo ou o caminho contém caracteres incompatíveis com uma regra literal. O histórico conserva a avaliação original.

## Importar um PR do GitHub

Em **Repositórios → Editar regras**, preencha **Projeto no GitHub** com `github/docs` ou a URL do projeto e salve. Em **Avaliar PR → Listar PRs abertos**, selecione uma linha para importar a revisão atual. A lista mostra dez PRs por página, ordenados pela última atualização. O filtro procura título, número, autor e branch apenas na página atual. Para projetos privados, conecte sua conta em **GitHub**.

O vínculo é opcional. No PUT de regras, `?github=org/repo` define a origem, `?github=` remove e omitir o parâmetro mantém o valor anterior. O POST autenticado `/api/github/pulls` recebe `repository` e `page` (a partir de 1). O vínculo bloqueia a prévia e o registro de PRs com outra origem GitHub. Avaliações manuais continuam disponíveis.

1. Em **Avaliar PR**, escolha o repositório local com as regras desejadas. Mantenha um repositório local por projeto GitHub, pois o histórico agrupa avaliações pelo nome local e número do PR.
2. Cole uma URL como `https://github.com/github/docs/pull/47393` e clique em **Importar PR**. A importação substitui o rascunho após confirmação. O servidor usa a conexão GitHub do usuário autenticado.
3. Confira a revisão e os arquivos. O nome de cada regra CI deve corresponder exatamente ao nome de um check run. Adicione as evidências manuais e escolha **Prévia** ou **Registrar avaliação**. A prévia usa o rascunho local. Ao registrar uma importação, o servidor consulta novamente o GitHub com a conexão da conta. **Desvincular e editar** converte o rascunho em uma avaliação manual.
4. Use **Atualizar PR** para consultar a revisão atual. Se projeto, número, SHA do PR, SHA da base e arquivos coincidirem, a interface preserva os testes manuais e a nota. Caso contrário, pede confirmação antes de limpar esses campos. Cancelar mantém o rascunho. Revisões antigas sem SHA da base também precisam ser atualizadas.

Ao integrar pela API, mantenha o objeto `github` completo da importação, incluindo `sha`, `baseSha` e `unresolved`. O registro retorna 409 sem gravar se faltar a base ou se houver divergência de revisão, arquivos, resultados, referências ou checks inconclusivos. Atualize a importação e revise os dados antes de reenviar. Se a consulta ao PR falhar, o registro é interrompido. Se apenas a fonte de checks estiver indisponível nas duas leituras, o relatório pode ser salvo com CI indisponível. O servidor usa o título e os dados do GitHub da nova leitura, preservando os campos locais `manual` e `note`. O detalhe do histórico inclui `githubVerified`, verdadeiro apenas para importações reconsultadas ao gravar. Esse indicador não garante que os checks passaram ou que o PR permaneceu inalterado desde então.

O POST autenticado `/api/github/import` recebe `url`. A leitura inclui caminhos antigos de arquivos renomeados e rejeita listas incompletas, mais de 3.000 arquivos e mudanças de SHA da base ou do PR durante a consulta. Checks indisponíveis, inconclusivos ou com nome duplicado não aprovam regras. A coleta considera até 1.000 check runs com filtro `latest`, sem consultar commit statuses legados. Apenas GitHub.com é aceito.

## Avaliar um PR pela API

Use uma conta já criada. A partir da raiz, no PowerShell, execute

```powershell
cd backend
$base = "http://127.0.0.1:8080/api"
$token = Invoke-RestMethod "$base/session" -SessionVariable session
$cred = Get-Credential -Message "Conta local do ReleaseBoard"
Invoke-RestMethod "$base/login" -WebSession $session -Method Post -Headers @{"X-CSRF-TOKEN"=$token.csrf} -Body @{username=$cred.UserName;password=$cred.GetNetworkCredential().Password}
$token = Invoke-RestMethod "$base/session" -WebSession $session
$headers = @{"X-CSRF-TOKEN"=$token.csrf}
$url = "$base/repositories/demo"
$repos = Invoke-RestMethod "$base/repositories" -WebSession $session
$repo = $repos | Where-Object name -eq demo
if ($repo) {
    $version = $repo.version
} else {
    $saved = Invoke-WebRequest -UseBasicParsing "${url}?expectedVersion=0" -Method Put -WebSession $session -Headers $headers -ContentType application/json -InFile examples/rules.json
    $version = [long]$saved.Headers["X-Rule-Version"]
}
Invoke-RestMethod "$url/evaluations?expectedVersion=$version" -Method Post -WebSession $session -Headers $headers -ContentType application/json -InFile examples/pr.json
Invoke-RestMethod "$base/logout" -Method Post -WebSession $session -Headers $headers
```
O PUT cria o repositório local ou substitui todas as regras (204). Use um identificador com letras ASCII, números, hífen ou sublinhado. A lista deve ser não vazia e sem duplicatas. Cada regra exige uma verificação. Para exigir duas, repita o padrão com fontes ou nomes diferentes.

```json
[
  {"pattern":"src/auth/**","source":"CI","check":"auth"},
  {"pattern":"src/auth/**","source":"MANUAL","check":"guest-login"}
]
```

O POST em `/evaluations` usa as regras salvas e grava uma nova avaliação no histórico da conta. Repositório desconhecido retorna 404. Padrão inválido ou resultado sem referência retorna 400.

```json
{
  "number":42,
  "files":["src/auth/permissions.ts"],
  "ci":{"auth":{"outcome":"PASSED","reference":"local/run/7"}},
  "manual":{}
}
```

Exemplo de resposta (200)

```json
{
  "id": 1,
  "repository": "demo",
  "number": 42,
  "findings": [
    {
      "rule": {"pattern":"src/auth/**","source":"CI","check":"auth"},
      "matchedFiles": ["src/auth/permissions.ts"],
      "state": "PASSED",
      "reason": "Verificação passou",
      "evidence": {"outcome":"PASSED","reference":"local/run/7"}
    },
    {
      "rule": {"pattern":"src/auth/**","source":"MANUAL","check":"guest-login"},
      "matchedFiles": ["src/auth/permissions.ts"],
      "state": "MISSING",
      "reason": "Verificação sem registro",
      "evidence": null
    }
  ]
}
```

Caminhos são relativos e usam barra normal. A comparação distingue maiúsculas e minúsculas. Aceitam-se arquivos literais ou diretórios com sufixo `/**` para qualquer profundidade. Apenas regras acionadas aparecem, em ordem de cadastro, com arquivos ordenados e sem repetição. Lista de arquivos obrigatória. Nenhuma correspondência produz `findings: []`.

Cada fonte usa o nome exato da verificação como chave. Informe um resultado por nome e uma referência (link ou nota do que foi observado). Para experimentar, substitua `manual` por `{"guest-login":{"outcome":"PASSED","reference":"QA confirmou acesso de convidado"}}`.

| Estado | Interpretação |
|---|---|
| PASSED | Registro explícito de sucesso |
| FAILED | Registro explícito de falha, com referência |
| NOT_APPLICABLE | Dispensa manual com justificativa, sem aprovação |
| MISSING | Fonte consultada, sem o registro exigido. Use `{}` para zero registros |
| UNAVAILABLE | Fonte omitida ou `null`. Não é possível concluir se houve teste |

## Testar e empacotar

Em `frontend/`, execute `npm test` para testar a classificação das avaliações, a troca de resultado e a reutilização de evidências. Os testes usam o executor nativo do Node. Execute `npm run build` para validar a compilação de produção.

Em `backend/`, execute `mvn verify` para compilar a interface, executar os testes do frontend e testar o núcleo, Spring MVC, autenticação e persistência com H2 em memória. O build incremental limpa a cópia dos arquivos gerados pelo Vite em `target/classes/static/assets` antes de copiar a versão atual. Para uma recompilação completa, use `mvn clean verify`.

Para exercitar a API de repositórios com um PostgreSQL exclusivo de teste, configure `RB_TEST_DB_URL`, `RB_TEST_JSON_TYPE=jsonb`, `DB_USER` e `DB_PASSWORD`. O teste grava dados de exemplo. Os testes de OAuth continuam usando H2. Para iniciar o pacote, execute `java -jar target/releaseboard-0.1.0-SNAPSHOT.jar`.

## Decisões e limites

`Evidence` avalia dados locais em Java puro. Spring Boot Web fornece HTTP, Jackson e Tomcat (NIO2 para evitar erro de loopback do seletor NIO no Windows). Spring Data JPA e Hibernate persistem a lista ordenada de regras em JSONB via driver PostgreSQL. Spring Boot Test fornece JUnit e MockMvc. O plugin Maven do Spring Boot gera o JAR executável.

O GitHub é consultado periodicamente nas telas de acompanhamento e sob demanda nas importações. A revalidação de importações consome chamadas adicionais e representa o momento da consulta. Dados de avaliações manuais são declarados pelo usuário. Não há sincronização por webhook nem bloqueio de merge.

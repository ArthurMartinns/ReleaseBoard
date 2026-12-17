# ReleaseBoard — especificação técnica v0.1

## Objetivo desta etapa

Definir um núcleo verificável para a primeira release: intervalo de commits fixado, evidências importadas do GitHub, verificações humanas e decisão registrada com histórico. O visual do protótipo anterior é descartável; esta especificação não depende dele.

## Decisão principal: o intervalo é imutável

Ao criar uma release, o usuário escolhe um repositório, uma referência de base e uma referência de destino. O sistema resolve as duas referências para **SHAs completos** e salva esses SHAs. Novos commits na branch não alteram silenciosamente a release. Para incluir mudanças posteriores, o usuário cria uma nova revisão da release, que fica registrada no histórico.

O sistema consulta a comparação `base...head` do GitHub para obter os commits incluídos. Para relacionar PRs, consulta os PRs associados aos commits e remove duplicatas. Um commit direto pode não ter PR: ele deve aparecer como **mudança sem PR**, nunca desaparecer do resumo. Em intervalos grandes, paginação e limites da API precisam ser tratados; um resultado truncado é marcado como **incompleto**, não como pronto.

Fontes: [comparar commits e listar PRs associados](https://docs.github.com/en/rest/commits/commits).

## Evidência de CI

O administrador do workspace seleciona quais workflows são exigidos. Para cada workflow, a release procura uma execução associada ao **SHA de destino**. Os estados exibidos são:

| Estado | Significado |
| --- | --- |
| Passou | Execução concluída com sucesso no SHA correto |
| Falhou | Execução concluída sem sucesso no SHA correto |
| Em andamento | Execução ainda sem conclusão |
| Ausente | Nenhuma execução aplicável encontrada |
| Desatualizado | A evidência exibida veio de uma sincronização antiga ou de outro SHA |
| Erro de sincronização | Não foi possível consultar o GitHub com confiança |

O produto não deve converter “ausente”, “em andamento” ou “erro” em “passou”. Cada item mostra nome do workflow, SHA, horário da execução, horário da última sincronização e link para a execução original. O GitHub permite filtrar workflow runs por `head_sha` e exige permissão **Actions: read** para esse endpoint. Fontes: [workflow runs](https://docs.github.com/en/rest/actions/workflow-runs), [workflows](https://docs.github.com/en/rest/actions/workflows).

## Verificação manual e riscos

Cada verificação manual possui título, responsável, estado, nota de evidência ou link, horário e autor da última alteração. Estados: `pendente`, `passou`, `falhou`, `não se aplica`. O estado `não se aplica` exige justificativa. Uma verificação `passou` exige ao menos uma descrição do que foi observado; o MVP não precisa armazenar arquivos.

Cada risco possui descrição, responsável, gravidade informada pela equipe e estado: `aberto`, `resolvido`, `aceito`. Aceitar um risco exige justificativa e identidade de quem aceitou.

Mudanças de estado criam eventos de auditoria. O evento registra autor, instante, tipo e valores antes/depois. Eventos não são editados pela interface.

## Regra de prontidão

“Pronta para decisão” significa apenas:

1. A sincronização de commits e PRs terminou sem truncamento.
2. Todos os workflows exigidos passaram para o SHA de destino.
3. Todas as verificações manuais foram concluídas ou dispensadas com justificativa.
4. Nenhum risco permanece aberto.

Mesmo nesse estado, **uma pessoa** registra a decisão `publicar`, `adiar` ou `cancelar`, com justificativa. O ReleaseBoard não executa o deploy. Uma falha ou evidência desconhecida impede o rótulo “pronta para decisão”, mas não esconde a opção de registrar uma decisão excepcional com justificativa explícita e destaque no histórico.

## Modelo de dados mínimo

- `workspace`: ID, GitHub repository ID, nome, installation ID, configuração de workflows exigidos.
- `member`: workspace, GitHub user ID, papel (`owner` ou `member`).
- `release`: ID, workspace, nome, base ref, base SHA, head ref, head SHA, revisão, estado, criador e datas.
- `sync_run`: release, tipo, início, fim, estado, erro resumido, quantidade de páginas e indicador de incompletude.
- `commit_snapshot`: release, SHA, URL, mensagem curta.
- `pull_request_snapshot`: release, número, URL, título, merge SHA, data de merge.
- `workflow_snapshot`: release, workflow ID, run ID, URL, head SHA, status, conclusion e horário.
- `manual_check`: release, título, responsável, estado, evidência, justificativa e datas.
- `risk`: release, descrição, responsável, gravidade, estado, justificativa e datas.
- `decision`: release, tipo, justificativa, autor e data.
- `audit_event`: release, ator, tipo, instante e mudança estruturada.

Índices únicos importantes: `(workspace_id, github_repository_id)`, `(release_id, commit_sha)`, `(release_id, pr_number)` e `(release_id, workflow_run_id)`. O sistema deve permitir sincronizações repetidas sem duplicar evidências.

## Integração e permissões

Uma **GitHub App** é a direção preferida para acesso a repositórios escolhidos pelo usuário. Antes de registrá-la, testar os endpoints com um repositório de demonstração e confirmar o conjunto mínimo de permissões. A comparação de commits usa **Contents: read**, PRs associados usam **Pull requests: read**, e execuções de workflows usam **Actions: read**. O aplicativo não precisa escrever em repositórios nem iniciar workflows no MVP. Fonte: [registro e permissões de GitHub Apps](https://docs.github.com/en/apps/creating-github-apps/registering-a-github-app/registering-a-github-app).

Tokens ficam apenas no servidor, protegidos em armazenamento apropriado; o navegador recebe somente dados autorizados para a pessoa autenticada. A integração deve respeitar paginação, rate limits, expiração de token e revogação da instalação. Uma falha de sincronização não apaga o último snapshot: ela o marca como desatualizado.

## Contrato inicial da API própria

| Método e rota | Finalidade |
| --- | --- |
| `GET /api/workspaces` | Listar repositórios conectados acessíveis ao usuário |
| `POST /api/workspaces/{id}/releases` | Criar release e fixar SHAs |
| `GET /api/releases/{id}` | Resumo e estado calculado |
| `POST /api/releases/{id}/sync` | Solicitar sincronização idempotente |
| `GET /api/releases/{id}/evidence` | Commits, PRs e workflows com fontes |
| `POST /api/releases/{id}/checks` | Criar verificação manual |
| `PATCH /api/checks/{id}` | Atualizar verificação e gerar auditoria |
| `POST /api/releases/{id}/risks` | Criar risco |
| `PATCH /api/risks/{id}` | Atualizar risco e gerar auditoria |
| `POST /api/releases/{id}/decisions` | Registrar decisão humana |
| `GET /api/releases/{id}/audit` | Consultar histórico |

Todas as rotas de escrita verificam autorização no workspace. O backend retorna estados explícitos para sincronização em andamento, evidência ausente e erro de origem. Evitar que dois pedidos simultâneos criem decisões conflitantes; usar controle de versão da release ou transação com bloqueio.

## Sequência de implementação

### Marco 1 — núcleo local, sem GitHub

Criar backend Spring Boot e PostgreSQL com `release`, checklist, riscos, decisão e auditoria. Alimentar uma release de demonstração por dados locais. Testar a regra de prontidão com casos positivos e negativos. Entrega verificável: API retorna estados corretos e impede acesso entre workspaces.

### Marco 2 — leitura real do GitHub

Conectar um repositório de demonstração, fixar SHAs, importar commits/PRs e workflows. Testar commit sem PR, CI ausente, CI de SHA errado, paginação e falha de sincronização. Entrega verificável: cada evidência mostra seu link original e horário de coleta.

### Marco 3 — interface útil

Redesenhar o frontend com base nos fluxos reais e em feedback de usuários, sem aproveitar a direção visual do protótipo anterior. Implementar lista de releases, detalhe, edição de checklist/riscos e histórico.

### Marco 4 — validação com pessoas

Convidar 2 ou 3 equipes pequenas para reconstruir uma entrega recente. Observar tempo gasto, dúvidas e evidências ausentes. Ajustar o produto antes de adicionar IA.

## Fora do MVP

Deploy automático, avaliação individual de colaboradores, pontuação opaca de risco, IA que recomenda publicar, múltiplos provedores Git e armazenamento de anexos sensíveis.

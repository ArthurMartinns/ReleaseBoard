# ReleaseBoard — plano de produto v0.1

## Proposta

**Para equipes pequenas que publicam software pelo GitHub**, o ReleaseBoard reúne, em uma única página, o que mudou em uma entrega, quais verificações passaram e o que ainda precisa de decisão humana. A página preserva links para as evidências originais.

O produto ajuda a responder: **“Temos evidências suficientes para publicar esta versão?”** Ele não aprova uma publicação automaticamente.

## Público inicial

Equipes de 2 a 10 pessoas que usam um repositório GitHub, pull requests e GitHub Actions, mas ainda coordenam a decisão de publicar em mensagens, planilhas ou anotações dispersas. O primeiro usuário a atender é quem organiza a entrega: QA, líder técnico ou desenvolvedor responsável pelo release.

## Problema a validar

Antes de publicar, alguém precisa descobrir quais mudanças entram na versão, se a CI passou, o que foi testado manualmente e quais riscos foram aceitos. Parte dessas informações vive no GitHub; parte depende de pessoas. Quando ficam separadas, é fácil perder contexto ou afirmar que algo foi verificado sem evidência.

**Hipótese:** uma página que reúne essas informações com fontes e responsáveis reduz o trabalho de preparação e torna pendências visíveis antes da decisão.

## Fluxo principal do MVP

1. O usuário entra com GitHub e escolhe **um repositório** ao qual tem acesso.
2. Cria uma release informando nome e referência de base e destino. O sistema mostra claramente quais commits e PRs entram nesse intervalo.
3. O sistema importa PRs mesclados e o estado mais recente dos workflows relevantes do GitHub Actions para a referência de destino.
4. A equipe registra verificações manuais em um checklist: descrição, responsável, estado, data e link ou nota de evidência.
5. A equipe registra riscos ou pendências, com responsável e decisão: aberto, resolvido ou aceito com justificativa.
6. A página da release apresenta um resumo com fontes. Uma pessoa registra a decisão final: publicar, adiar ou cancelar, com autor e data.

## Regras de produto

- **Toda afirmação tem origem.** PRs e workflows apontam para o GitHub; verificações humanas mostram quem registrou e quando.
- **Falha e ausência de evidência são estados diferentes.** “Não executado” não aparece como “aprovado”.
- **O sistema informa, não decide.** Nenhuma pontuação de IA aprova uma release.
- **Dados importados podem ficar desatualizados.** Mostrar horário da última sincronização e permitir atualizar.
- **Uma release tem histórico.** Alterações em checklist, riscos e decisão final ficam registradas.

## Escopo da primeira versão

### Incluir

- Login com GitHub e seleção de um repositório.
- Criação e listagem de releases para esse repositório.
- PRs mesclados no intervalo escolhido, com links e estados claros.
- Estado dos workflows selecionados, com link para cada execução.
- Checklist manual e registro de riscos.
- Página de resumo compartilhável apenas com membros autorizados.
- Histórico mínimo de alterações e decisão final humana.

### Adiar

- IA generativa e análise automática de risco.
- Seleção automática dos testes que devem rodar.
- Vários provedores Git ou CI.
- Publicação ou deploy disparado pelo ReleaseBoard.
- Métricas de produtividade ou avaliação individual de pessoas.
- Cobrança, organizações complexas e permissões granulares.

## Primeiras telas

1. **Repositórios:** escolher o repositório e ver releases recentes.
2. **Nova release:** nome, referências de base e destino, prévia do intervalo.
3. **Release:** resumo, PRs, CI, verificações manuais, riscos e decisão.
4. **Histórico:** quem alterou cada evidência e quando.

## Modelo de dados inicial

- **Workspace:** repositório GitHub e configuração de workflows relevantes.
- **Release:** nome, referências e SHAs fixados no momento da criação, estado, autor, datas e última sincronização.
- **PullRequestSnapshot:** número, título, URL, SHA de merge, data de merge e estado importado.
- **WorkflowRunSnapshot:** workflow, URL, SHA, conclusão, data e momento da sincronização.
- **CheckItem:** descrição, estado (`pendente`, `passou`, `falhou`, `não se aplica`), responsável, evidência e datas.
- **Risk:** descrição, gravidade informada pela equipe, responsável, estado e justificativa de aceite.
- **Decision:** `publicar`, `adiar` ou `cancelar`, autor, justificativa e data.
- **AuditEvent:** tipo de alteração, autor, data e valores relevantes.

## Critérios de aceitação do primeiro fluxo

- É possível criar uma release de um repositório real e conferir os PRs importados com os links originais.
- O estado de CI exibido corresponde ao SHA da release, e uma execução ausente é marcada como ausente.
- Uma pessoa consegue registrar um teste manual e outra consegue ver responsável, resultado e evidência.
- Um risco aberto permanece visível no resumo; um risco aceito exige justificativa.
- A decisão final registra autor e data e não apaga o histórico anterior.
- Uma pessoa sem acesso ao workspace não consegue ver a release.

## Validação antes de ampliar o escopo

Conversar com 3 a 5 profissionais que participam de releases em equipes pequenas. Pedir que mostrem uma entrega recente e observar:

1. Onde consultaram PRs, CI, testes manuais e riscos.
2. O que precisaram perguntar a outra pessoa.
3. Quanto tempo levou para montar uma visão confiável da entrega.
4. Se voltariam a usar uma página compartilhada para a próxima release.

**Sinal para continuar:** pelo menos duas equipes conseguem usar o fluxo em uma entrega real e identificam uma pendência ou economizam trabalho concreto. **Sinal para mudar o produto:** a informação já está reunida em uma ferramenta que usam bem, ou a decisão depende de dados que este MVP não consegue obter.

## Primeiro ciclo de implementação

1. Desenhar os estados da página de release com dados de exemplo realistas: completo, CI falhou e evidência pendente.
2. Implementar autenticação GitHub com as menores permissões necessárias; documentar exatamente os dados lidos e armazenados.
3. Fixar o intervalo da release por SHA e importar PRs e workflows com tratamento de paginação, rate limit e sincronização parcial.
4. Implementar checklist, riscos e histórico de alterações.
5. Testar o fluxo de ponta a ponta com um repositório de demonstração e usuários convidados.

## Decisões abertas

- Confirmar se o primeiro público usa apenas GitHub Actions ou se há CI externa.
- Definir se a release será criada a partir de duas tags, de duas branches ou de dois commits. O MVP deve oferecer uma opção simples e mostrar os SHAs usados.
- Escolher a política de acesso da página compartilhada e o período de retenção dos dados importados.
- Validar com usuários quais verificações manuais são indispensáveis no checklist inicial.

## Direção técnica provisória

React e TypeScript no frontend; Java e Spring Boot no backend; PostgreSQL para releases, evidências e histórico. Integração com GitHub por OAuth ou GitHub App, escolhida após definir as permissões mínimas e o fluxo de instalação. Processamento de sincronização separado da requisição web. IA fica fora do primeiro release para que o valor do produto seja testado sem depender dela.

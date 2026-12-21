# ReleaseBoard em 21 de dezembro de 2026

## O problema central

Uma mudança em `src/auth/**` pode ter CI verde e continuar sem teste de login manual. O ReleaseBoard identifica qual regra exigiu cada teste, quais arquivos a ativaram e que evidência foi registrada. A direção B da [análise estratégica](analise-estrategica.md) orienta esse escopo. Os planos anteriores de orquestrar releases e deploys ficam fora do fluxo atual.

## Como o produto chegou até aqui

| Etapa no Git | Efeito no produto |
| --- | --- |
| `aa31e20` a `b843b5f` | Motor Java, regras persistidas por repositório e API de avaliação |
| `9654c47` e `c8e8793` | Contas locais, isolamento por proprietário, histórico e migração para PostgreSQL com Flyway |
| `ba9e3b9` | Interface React para cadastrar regras, avaliar, comparar e localizar pendências |
| `fe86f1d` e `d0e28ee` | OAuth e leitura de PRs, arquivos e checks com a autorização da conta |
| `9b2ac75` | Visibilidade de senhas nos formulários de acesso |
| `f523a2b` | Conferência da revisão do GitHub ao salvar e dispensa justificada de verificações manuais |
| `fd1799d` | Central de PRs, comparação com o GitHub e fila de prioridades no painel |
| `ccb5032` a `c672bfa` | Acompanhamento de encerramentos e reaberturas, identificação de arquivos sem regra e criação de regras pelo relatório |

O ciclo atual registra as versões das regras e protege a edição e a avaliação contra alterações concorrentes.

## Arquitetura e regras

1. **Sessão e propriedade.** Spring Security protege a API com sessão e CSRF. As configurações usam a chave `usuário:repositório`. O histórico usa o usuário autenticado nas consultas. O vínculo com um projeto GitHub é opcional e específico da configuração.
2. **Edição.** `Workspace.jsx` controla navegação e chamadas. `Editors.jsx` recebe caminhos e resultados locais. `GitHubImport.jsx` consulta o backend. O navegador não recebe o token OAuth. A prévia aceita regras de rascunho e não cria histórico.
3. **Importação e registro.** `GitHubEndpoints` e `RepositoryApi` usam o mesmo serviço de leitura. Ao registrar uma importação, o backend confere o vínculo antes da consulta e verifica se a configuração mudou durante a leitura. A coleta compara a revisão, a base e a quantidade de arquivos no começo e no fim. A avaliação usa os arquivos, o título e a CI dessa leitura. Nota e resultados manuais são declarações locais.
4. **Motor.** `Evidence` é independente de HTTP e persistência. Compara caminhos literais ou prefixos terminados em `/**`, com distinção de maiúsculas. Cada regra acionada gera um resultado, mesmo quando várias regras usam o mesmo nome de teste. Resultados são identificados por fonte e nome exato. Uma fonte indisponível é diferente de uma fonte consultada sem registro.
5. **Histórico.** Cada registro acrescenta uma linha em `rb_evaluation`. O JSONB guarda o PR e o relatório da época. Os resumos usam colunas próprias. A comparação recupera a avaliação anterior do mesmo usuário, nome local e número de PR. A visão geral considera a mais recente de cada par. Ela representa o último registro conhecido e pode ficar desatualizada após novos commits.

## Decisões desta entrega

- Uma dispensa manual exige justificativa. Ela resolve a pendência daquela verificação sem produzir evidência de execução. Um resultado de CI não pode ser dispensado. Se outro teste continua pendente, o PR continua na fila de pendências.
- O novo campo `exempted` começa em zero na migração V5. As avaliações antigas permanecem legíveis. O servidor só registra `githubVerified` para importações reconsultadas. Uma importação sem `baseSha` exige atualização antes de outro registro.
- Nova revisão, nova base ou arquivos diferentes impedem o reaproveitamento automático dos testes manuais no editor. Alterações apenas nos checks permitem manter o trabalho local. Uma divergência no registro devolve 409 e preserva o rascunho para revisão.
- O painel e a central de PRs sincronizam os projetos vinculados a cada cinco minutos enquanto estão visíveis. A consulta compara os commits e os checks aplicáveis com o registro histórico. Ao salvar, uma nova leitura completa confere os arquivos. O registro manual continua disponível e tem origem identificada no detalhe.
- A migração V6 separa o último estado observado no GitHub do relatório da avaliação. Apenas PRs com fechamento ou integração confirmados saem dos indicadores. Os demais continuam na fila mesmo que a consulta falhe.
- Um PR pode passar em todas as verificações exigidas e ainda incluir arquivos sem regra. A prévia e o relatório mostram esses caminhos. No relatório, **Criar regra** abre um rascunho para o caminho exato quando o vínculo é compatível e o caminho ainda não tem regra. Depois de salvar, a central indica se a avaliação ficou desatualizada.

- A migração V7 preserva o conjunto atual de cada repositório como versão 1. Autor e data das configurações anteriores ficam desconhecidos. Cada alteração posterior registra a conta, o horário, o vínculo e a lista completa de regras. Avaliações novas apontam para a versão usada. A comparação da central continua considerando apenas as regras aplicáveis ao PR.
- Na edição, uma alteração concorrente preserva o rascunho e mostra as diferenças entre a versão de origem e a atual. Na avaliação, a interface exige uma nova prévia quando detecta a mudança. O servidor verifica a versão novamente dentro da transação que registra o relatório.

## Próximas prioridades

| Ordem | Lacuna | Próximo avanço verificável |
| --- | --- | --- |
| 1 | A sincronização depende da aba aberta. | Avaliar um receptor de webhooks do GitHub com validação de assinatura, deduplicação e tratamento das entregas fora de ordem. Preservar a consulta local para quem não expõe o servidor. |
| 2 | A consulta individual é limitada a três PRs por vínculo em cada sincronização. Um PR reaberto pode demorar a reaparecer se estiver fora das páginas carregadas. | Medir a cota consumida e o tempo até a confirmação por projeto. Avaliar consultas condicionais e ajustar a frequência. |
| 3 | Trocar o vínculo de um repositório local pode agrupar PRs de origens distintas. | Definir uma identidade estável por projeto, preservando a navegação de registros legados. Hoje a comparação sinaliza a mudança de origem. |
| 4 | O navegador recebe todos os resumos para calcular totais e filtrar o histórico. | Paginar no servidor com índice por conta e manter uma consulta separada para a última avaliação de cada PR. Verificar que os totais independem da página. |
| 5 | Falta medir se as regras detectam omissões úteis no dia a dia. | Em pilotos autorizados, registrar lacunas descobertas, dispensas recorrentes e tempo para configurar regras. Usar os achados para decidir se vale ampliar as integrações. |

Antes de uma implantação compartilhada, revisar o cadastro aberto, a proteção das credenciais locais e a política de retenção. A aplicação continua configurada para uso local. As instruções de execução e o contrato da API estão no [README](../README.md).

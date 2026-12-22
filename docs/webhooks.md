# Webhooks e GitHub Checks

O servidor deve estar em execução. Use uma instância por banco e um vínculo entre conta local, repositório local e projeto GitHub. A consulta periódica continua disponível.

## Sincronização

1. Cadastre a conta e vincule o projeto em **Repositórios**. Para projeto privado, [conecte a GitHub App](guia-tecnico.md#github-app-e-oauth-local).
2. Use um proxy HTTPS para expor somente `POST /api/github/webhook` no mesmo caminho em `127.0.0.1:8080`. Preserve os cabeçalhos e o corpo original.
3. Gere um segredo aleatório exclusivo e guarde-o em um gerenciador de senhas. No webhook do repositório no GitHub, use esse segredo, a URL HTTPS, JSON e verificação TLS. Assine **Pull requests** e **Check runs**.
4. No PowerShell, dentro de `backend`, substitua os exemplos pelos nomes cadastrados. Com o PostgreSQL disponível, execute os comandos abaixo.

```powershell
$env:RB_ACCOUNT = 'alice'
$env:RB_REPOSITORY = 'api'
$env:RB_PROJECT = 'org/api'
$env:RB_WEBHOOK_SECRET = (Get-Credential -UserName webhook -Message 'Informe o segredo do webhook').GetNetworkCredential().Password
$env:RB_PUBLISH_CHECKS = 'false'
mvn spring-boot:run
```

Sem segredo, a rota responde 404. O receptor valida HMAC-SHA256 e limita o corpo a 2 MiB. Confira **Recent Deliveries** no GitHub. Um ping válido retorna 204 e uma entrega aceita retorna 202. Solicite reenvio se falhar antes do aceite.

Em modo de leitura, registre uma avaliação importada e envie um novo commit com a aba fechada. Ao voltar, confira o aviso na central. Teste fechar e reabrir o PR. Eventos de check sem PR associado não geram tarefas, o que pode ocorrer em forks.

## Publicação opcional

O assistente cria a GitHub App com leitura de checks. Altere **Repository permissions → Checks** para **Read and write**, aprove a mudança na instalação e reconecte a conta. Defina `RB_PUBLISH_CHECKS=true` e reinicie. Isso permite publicações reais no projeto configurado.

Abra um PR de teste com uma verificação manual obrigatória. O check **ReleaseBoard #N** deve indicar falha. Registre o resultado manual e confira a atualização. O resumo só contém contagens. Sem regras aplicáveis, o resultado é neutro. Arquivos sem regra são informativos. O prefixo `ReleaseBoard #` é reservado e ignorado na leitura de CI.

O servidor consulta o estado atual e só reaproveita evidências manuais verificadas para a mesma regra, projeto, PR, revisão, base e arquivos. As consultas automáticas preservam o histórico humano. Mudanças de regras enfileiram PRs com resultados publicados ainda armazenados.

## Operação

A fila persistente tenta cada tarefa até seis vezes, com espera crescente. Consulte os logs e a tabela `rb_github_job`. Linhas com `attempts = 6` esgotaram as tentativas. Corrija a causa e gere um novo evento. A limpeza diária remove entregas finalizadas há mais de sete dias.

O servidor deduplica por entrega e PR e evita republicar o mesmo resultado no mesmo commit. Uma interrupção entre a resposta do GitHub e a gravação local pode duplicar um check. Como o nome varia por PR, evite usá-lo como verificação obrigatória fixa da branch.

Para desligar a publicação, reinicie com `RB_PUBLISH_CHECKS=false`. Para desligar a integração, desative o webhook no GitHub, remova `RB_WEBHOOK_SECRET` e reinicie. Tarefas pendentes permanecem no banco.

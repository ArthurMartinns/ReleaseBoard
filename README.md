# ReleaseBoard

O backend identifica verificações exigidas pelos arquivos de um PR e explica quais têm evidência. O escopo segue a [direção B da análise estratégica](docs/analise-estrategica.md). O [plano original](docs/plano-de-produto.md) e a [especificação v0.1](docs/especificacao-tecnica-v0.1.md) descrevem uma proposta mais ampla.

- `backend/` contém o projeto Maven, exemplos e testes.
- `frontend/` fica reservado para uma etapa futura.

## Executar localmente

Use JDK 21, Maven 3.9 e PostgreSQL (testado com 18). Em PowerShell, a partir da raiz, use um banco exclusivo de desenvolvimento. Se preferir criar um banco descartável com Docker, execute a primeira linha com o Docker ativo e aguarde o PostgreSQL iniciar.

```powershell
docker run --rm -d --name rb-local -p 127.0.0.1:55432:5432 -e POSTGRES_USER=releaseboard -e POSTGRES_PASSWORD=releaseboard -e POSTGRES_DB=releaseboard postgres:18
cd backend
$env:DB_URL = "jdbc:postgresql://127.0.0.1:55432/releaseboard"
mvn spring-boot:run
```

Para PostgreSQL já instalado, crie o banco e informe `DB_URL`, `DB_USER` e `DB_PASSWORD` antes de iniciar. Os padrões são `jdbc:postgresql://localhost:5432/releaseboard`, usuário e senha `releaseboard`. Use essas credenciais apenas em ambiente descartável. O Hibernate cria ou atualiza a tabela a partir da entidade com `ddl-auto=update`. O usuário precisa de permissão para isso. A API escuta em 127.0.0.1 sem autenticação. Ctrl+C encerra a aplicação. Para descartar o contêiner e os dados do exemplo, use `docker stop rb-local`.

## Reproduzir o exemplo

Em outro PowerShell, a partir da raiz, execute

```powershell
cd backend
$url = "http://127.0.0.1:8080/api/repositories/demo"
curl.exe -i -X PUT -H "Content-Type: application/json" --data-binary "@examples/rules.json" $url
curl.exe -H "Content-Type: application/json" --data-binary "@examples/pr.json" "$url/evaluations"
```

O PUT cria o repositório local ou substitui todas as regras (204). Use um identificador com letras ASCII, números, hífen ou sublinhado. A lista deve ser não vazia e sem duplicatas. Cada regra exige uma verificação. Para exigir duas, repita o padrão com fontes ou nomes diferentes.

```json
[
  {"pattern":"src/auth/**","source":"CI","check":"auth"},
  {"pattern":"src/auth/**","source":"MANUAL","check":"guest-login"}
]
```

O POST avalia o PR informado sem gravá-lo. Repositório desconhecido retorna 404. Padrão inválido ou resultado sem referência retorna 400.

```json
{
  "number":42,
  "files":["src/auth/permissions.ts"],
  "ci":{"auth":{"outcome":"PASSED","reference":"local/run/7"}},
  "manual":{}
}
```

Resposta esperada (200)

```json
{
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
| MISSING | Fonte consultada, sem o registro exigido. Use `{}` para zero registros |
| UNAVAILABLE | Fonte omitida ou `null`. Não é possível concluir se houve teste |

## Testar e empacotar

Execute em `backend/`. Sem RB_TEST_DB, apenas o núcleo é testado e o teste de integração é ignorado.

```powershell
mvn test
mvn clean verify
```

Para incluir o teste Spring MVC com PostgreSQL, configure as mesmas variáveis de conexão em um banco de teste. O teste grava um repositório com identificador aleatório.

```powershell
$env:RB_TEST_DB = "true"
mvn clean verify
Remove-Item Env:RB_TEST_DB
java -jar target/releaseboard-0.1.0-SNAPSHOT.jar
```

## Decisões e limites

`Evidence` avalia dados locais em Java puro. Spring Boot Web fornece HTTP, Jackson e Tomcat (NIO2 para evitar erro de loopback do seletor NIO no Windows). Spring Data JPA e Hibernate persistem a lista ordenada de regras em JSONB via driver PostgreSQL. Spring Boot Test fornece JUnit e MockMvc. O plugin Maven do Spring Boot gera o JAR executável.

Os resultados recebidos são considerados da mesma revisão do PR. Para integrar GitHub, será preciso autorizar leitura, fixar o SHA, paginar arquivos e execuções, mapear verificações e novas tentativas e tratar resultados em andamento, antigos e coletas incompletas. Uma lista parcial de arquivos não permite determinar todas as regras acionadas. Verificações manuais ainda precisam de uma fonte própria com autor e histórico.

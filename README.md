# payflow

Carteira digital simulada: contas, transferências instantâneas com limites, extrato e notificações por eventos. Projeto de portfólio, com dinheiro fictício, feito para mostrar como tratar consistência, concorrência e segurança em um sistema de pagamentos.

> **Não há login.** Quem acessa a api vê e movimenta qualquer conta. É uma limitação assumida deste portfólio, e por isso tudo só abre na própria máquina. Veja [Próximos passos](#próximos-passos).

| Conferir antes de enviar | Resultado, extrato e notificação |
|---|---|
| ![Tela de confirmação da transferência, com valor, origem e destino](docs/prints/confirmacao.jpg) | ![Transferência concluída, com saldo, extrato e notificação atualizados](docs/prints/resultado.jpg) |

## Arquitetura

```mermaid
flowchart LR
    web["web<br/>React + TypeScript<br/>nginx"] -->|HTTP + JSON| api

    subgraph api["api (Java 25 + Spring Boot)"]
        transfer["transferências<br/>e livro-razão"]
        publisher["publicador<br/>da outbox"]
        consumer["consumidor de<br/>notificações"]
    end

    transfer -->|"saldo, lançamentos e evento<br/>na mesma transação"| db[("PostgreSQL 18<br/>TLS")]
    db -->|eventos pendentes| publisher
    publisher --> kafka[["Kafka 4.4<br/>payflow.transfers"]]
    kafka --> consumer
    consumer -->|uma notificação por evento e conta| db
```

A api é um serviço só. O consumidor fica em um pacote separado e conhece apenas o evento, então pode virar outro serviço sem mudar o resto.

| Pasta | Conteúdo |
|---|---|
| `api` | Java 25, Spring Boot 4, Flyway, Spring Kafka |
| `web` | React 19, TypeScript, Vite, TanStack Query |
| `infra`, `scripts` | configuração do Postgres e certificado de desenvolvimento |
| `.github` | CI e Dependabot |
| `.claude` | subagentes e skills usados no desenvolvimento |

## Como rodar

Você precisa do Docker e do Git. Os comandos são para o PowerShell, na raiz do projeto.

1. Crie o `.env` a partir do exemplo e troque os valores (o arquivo explica como gerar cada um):

   ```powershell
   Copy-Item .env.example .env
   ```

2. Gere o certificado TLS de desenvolvimento do banco:

   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\gerar-certificados-dev.ps1
   ```

3. Suba tudo. A primeira vez baixa as imagens e leva alguns minutos:

   ```powershell
   docker compose up -d --build
   ```

4. Abra <http://localhost:3000>. Três contas de exemplo já vêm com saldo. A documentação da api fica em <http://localhost:8080/swagger-ui.html>.

Use `localhost`, e não `127.0.0.1`: a api só aceita chamadas do navegador vindas desse endereço. Para desligar sem perder os dados, rode `docker compose stop`.

### Testes

Com o Docker aberto, porque os testes da api sobem um PostgreSQL e um Kafka próprios. Precisa do Java 25 ou mais novo e do Node 24. Rode cada comando a partir da raiz.

```powershell
cd api; .\mvnw.cmd verify
```

```powershell
cd web; npm ci; npm run lint; npm test
```

O CI roda os dois a cada push e pull request, mais o `npm audit` e o build do web.

## Decisões

### Livro-razão de partidas dobradas
Todo movimento grava um débito e um crédito que somam zero. O saldo fica guardado na conta, para ser lido rápido, e muda na mesma transação dos lançamentos. Os testes conferem que ele é sempre igual à soma dos lançamentos. O depósito inicial sai de uma conta interna, a única que pode ficar negativa: dinheiro não aparece do nada. Valores são centavos em inteiros, nunca ponto flutuante.

### Idempotência
`POST /transfers` exige uma `Idempotency-Key`. Repetir o pedido com a mesma chave devolve o resultado original sem mover dinheiro de novo, e a mesma chave com outros dados é recusada. Quem decide a corrida entre dois pedidos iguais é um índice único no banco. O web cria a chave quando a pessoa confirma e a reaproveita em "Tentar de novo"; se a resposta se perde, ele diz que não sabe o resultado, em vez de afirmar que falhou.

### Bloqueio
As duas contas são bloqueadas no banco, sempre em ordem de id, antes de ler o saldo e o limite do dia. A ordem fixa evita deadlock entre A→B e B→A. Um teste solta 50 transferências ao mesmo tempo e confere que a soma dos saldos não muda e nenhum fica negativo; uma restrição no banco é a última barreira.

### Limites
Há um limite por transferência (R$ 5.000) e um por dia (R$ 10.000), contado a partir da meia-noite de São Paulo. Os dois são configuráveis. A transferência recusada também fica registrada, e só quem paga é avisado.

### Outbox
Gravar no banco e publicar no Kafka são duas operações que podem falhar separadas. Por isso o evento é gravado em uma tabela na mesma transação da transferência, e um publicador o envia depois. Com o Kafka fora do ar, as transferências continuam, e os eventos saem em ordem quando ele volta.

### Consumidor idempotente
A outbox entrega "pelo menos uma vez", então um evento pode chegar repetido. Uma chave única por evento e conta garante uma notificação só. Mensagem malformada é descartada sem travar a fila; falha temporária, como o banco fora do ar, é tentada de novo.

## Segurança e criptografia

- **Em trânsito:** a api só fala com o banco por TLS e confere o certificado (`verify-full`). O banco recusa conexão sem TLS.
- **Em repouso:** o CPF é cifrado com AES-256-GCM. Para achar duplicados sem decifrar, guarda-se também um HMAC-SHA256, com outra chave. As respostas mostram só três dígitos, e o documento nunca vai para log nem evento.
- **Entrada:** campos validados, corpo de até 16 KB, JSON estrito (`10.5` não vira `10`) e SQL só com parâmetros. Erros seguem o Problem Details (RFC 9457), sem detalhes internos.
- **Navegador:** CORS só para a origem do web, Content-Security-Policy sem script nem estilo embutido, e recusa de endereço desconhecido no `Host`, contra DNS rebinding.
- **Kafka:** só JSON dos dois tipos conhecidos, com tamanho máximo. A mensagem nunca escolhe qual classe será criada.
- **Contêineres:** api e web rodam sem root, com disco só de leitura e sem privilégios extras. As portas só abrem em `127.0.0.1`.
- **Segredos:** só em variáveis de ambiente. `.env` e certificados ficam fora do Git.

### Limitações conhecidas

- Sem login nem autorização, como dito no início.
- O cadastro responde "documento já cadastrado", o que permite descobrir se um CPF tem conta. Com login e limite de tentativas, isso deixaria de ser aberto.
- O navegador fala com a api por HTTP, e o Kafka local não usa TLS nem senha. Os dois só são alcançados na própria máquina.
- O Kafka tem um nó só: em uma queda de energia, uma notificação recém-publicada pode se perder. Saldo e extrato não são afetados.
- Os eventos já enviados ficam na tabela da outbox, sem limpeza automática.
- As chaves de criptografia não têm rotação.

## Como foi feito

O projeto foi desenvolvido com o Claude Code. Eu defini o escopo, as regras e os critérios de aceite, aprovei o plano e fiz os commits. Um agente orquestrador dividiu o trabalho entre seis subagentes, cada um com as próprias pastas:

| Subagente | Papel |
|---|---|
| `backend-java` | código da api |
| `test-engineer` | testes, escritos a partir do contrato |
| `frontend-react` | telas |
| `infra-ci` | contêineres, CI e Dependabot |
| `money-reviewer` | revisão das regras de dinheiro, só leitura |
| `security-reviewer` | revisão de segurança, só leitura |

Três skills do projeto sustentam o processo: `payflow-conventions` é o contrato entre os agentes, `etapa-pronta` confere os critérios de cada etapa e `bloco-commit` monta os commits. As regras estão no [CLAUDE.md](CLAUDE.md) e em [.claude](.claude).

Quem escreve o código não escreve os testes nem faz a revisão, e isso pegou erros reais. Dois exemplos: um pedido com formato de resposta não aceito movia o dinheiro e só depois devolvia erro, e um site malicioso conseguiria ler as contas por DNS rebinding.

## Próximos passos

- **Login e autorização** com OAuth2, para cada pessoa ver só a própria conta.
- **Worker separado** para as notificações, já que o consumidor só depende do evento.
- **DynamoDB** para as notificações, que são muitas, simples e lidas por conta.
- **Observabilidade** com métricas e rastreamento no Grafana, começando por eventos pendentes e transferências recusadas.
- **AWS**, com banco gerenciado, segredos no Secrets Manager e chaves no KMS.

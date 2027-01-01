---
name: payflow-conventions
description: Convenções do payflow (pacotes, endpoints, erros, dinheiro, datas, eventos e idioma). Use ao escrever, testar ou revisar qualquer parte da api ou do web.
user-invocable: false
---

# Convenções do payflow

Este é o contrato entre os agentes. Quem escreve os testes e quem escreve o código partem daqui. Se algo precisar mudar, diga no relatório em vez de mudar por conta própria.

## Pacotes da api (`com.payflow`)

| Pacote | Conteúdo |
|---|---|
| `account` | conta, titular, cifra e hash do documento |
| `ledger` | lançamentos de partidas dobradas e extrato |
| `transfer` | transferência, limites e idempotência |
| `outbox` | eventos pendentes e publicador agendado |
| `notification` | consumidor Kafka e notificações |
| `shared` | erros, configuração e utilitários comuns |

## Endpoints

| Método e caminho | Uso |
|---|---|
| `GET /accounts?page=0&size=20` | contas de clientes, da mais antiga para a mais nova |
| `POST /accounts` | cria conta: `holderName`, `document` |
| `GET /accounts/{id}` | dados e saldo |
| `GET /accounts/{id}/statement?page=0&size=20` | extrato, do mais recente para o mais antigo |
| `POST /transfers` | transfere; cabeçalho `Idempotency-Key` obrigatório |
| `GET /accounts/{id}/notifications?page=0&size=20` | notificações, da mais recente para a mais antiga |

- Ids são UUID. `size` vai até 100. `Idempotency-Key` tem de 1 a 64 caracteres entre letras sem acento, números, `-` e `_`.
- Conta na resposta: `id`, `holderName`, `maskedDocument` (`***.***.789-**`), `balanceCents`.
- Corpo da transferência: `payerAccountId`, `payeeAccountId`, `amountCents`.
- Transferência na resposta 201: `id`, `payerAccountId`, `payeeAccountId`, `amountCents`, `status` (`COMPLETED`), `createdAt`. A rejeitada responde com o erro 422 e fica gravada com `status` `REJECTED` e o `code` em `rejection_reason`.
- Item do extrato: `id`, `type` (`DEPOSIT` ou, a partir da Etapa 2, `TRANSFER`), `amountCents` com sinal (negativo saiu, positivo entrou), `counterpartyName` (nome do titular da outra conta na transferência; `null` no depósito, porque a conta `SYSTEM` não aparece na api), `createdAt`.
- Item de notificação: `id`, `type` (`TRANSFER_SENT`, `TRANSFER_RECEIVED` ou `TRANSFER_REJECTED`), `transferId`, `amountCents` (sempre positivo), `rejectionReason` (nulo, salvo na rejeitada), `createdAt` (o `occurredAt` do evento).
- Páginas: `items`, `page`, `size`, `totalItems`.

## Erros (Problem Details, RFC 9457)

`application/problem+json` com `type`, `title`, `status`, `detail` em português e a propriedade extra `code`, que o web usa para escolher a mensagem. Nunca inclua stack trace, nome de classe, SQL nem o documento.

| Status | `code` | Quando |
|---|---|---|
| 400 | `INVALID_REQUEST` | campo, id, paginação ou cabeçalho inválido ou ausente |
| 404 | `ACCOUNT_NOT_FOUND` | conta inexistente |
| 409 | `DOCUMENT_ALREADY_REGISTERED` | documento repetido |
| 422 | `SAME_ACCOUNT` | pagador igual ao recebedor; não é registrada |
| 422 | `INSUFFICIENT_BALANCE` | registrada como `REJECTED` |
| 422 | `TRANSFER_LIMIT_EXCEEDED` | registrada como `REJECTED` |
| 422 | `DAILY_LIMIT_EXCEEDED` | registrada como `REJECTED` |
| 422 | `IDEMPOTENCY_KEY_REUSED` | mesma chave com corpo diferente |
| 500 | `INTERNAL_ERROR` | falha inesperada, com texto genérico |

O corpo da requisição tem no máximo 16 KB. Rota inexistente (404), método (405), formato de resposta (406), corpo grande demais (413) e tipo de conteúdo (415) mantêm o próprio status, com `code` `INVALID_REQUEST`.

Chamada do navegador: só a origem do web (`PAYFLOW_WEB_ORIGIN`, padrão `http://localhost:3000`) é aceita em `/accounts` e `/transfers`. Outra origem recebe 403 com `code` `INVALID_REQUEST`, sem executar nada. O mesmo 403 vale, em qualquer rota, para um `Host` fora de `PAYFLOW_ALLOWED_HOSTS` (padrão `localhost,127.0.0.1,[::1]`), o que barra DNS rebinding. Toda resposta da aplicação leva `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` e `Cache-Control: no-store`.

Transferência concluída devolve 201. Repetir a mesma chave com o mesmo corpo devolve a resposta original, seja ela concluída ou rejeitada, sem mover dinheiro de novo. A chave é única no sistema inteiro.

## Dinheiro e livro-razão

- Centavos em `long` e `BIGINT`. Nunca `double`, `float` nem reais na api.
- Todo movimento gera um débito e um crédito que somam zero.
- O saldo fica guardado na conta e muda na mesma transação dos lançamentos. Ele sempre é igual à soma dos lançamentos da conta.
- O depósito inicial sai de uma conta interna do sistema (`SYSTEM`). Só ela pode ficar negativa, e ela não aparece na api nem aceita transferências.
- Contas de clientes têm `CHECK` no banco impedindo saldo negativo.
- O bloqueio das duas contas é feito no `SELECT`, em ordem de id. O Hibernate gera `FOR NO KEY UPDATE`, variante do `FOR UPDATE` no PostgreSQL que também serializa as mudanças de saldo.

## Transferências e limites

- `amountCents` vai de 1 a 100.000.000.000 (R$ 1 bilhão); fora disso é `INVALID_REQUEST` e nada é gravado.
- Limites em `payflow.transfer.max-amount-cents` (padrão 500.000, R$ 5.000) e `payflow.transfer.daily-limit-cents` (padrão 1.000.000, R$ 10.000). Atingir o limite exato é permitido.
- O limite diário soma as transferências `COMPLETED` do pagador desde a meia-noite de São Paulo.
- Ordem das verificações: formato (400), mesma conta, chave já usada, contas existentes (404), limite por transferência, limite diário, saldo. Vale o primeiro erro.
- Só transferências concluídas ou rejeitadas ocupam a chave. Erros 400, 404 e `SAME_ACCOUNT` não gravam nada.

## Datas

- No banco e na api: UTC (`timestamptz`, `Instant`, ISO 8601 com `Z`).
- `America/Sao_Paulo` na exibição e, como única exceção, para definir onde começa o dia do limite diário.

## Eventos

- Tópico `payflow.transfers`. Tipos `transfer.completed` e `transfer.rejected`.
- JSON com `eventId`, `type`, `occurredAt`, `transferId`, `payerAccountId`, `payeeAccountId`, `amountCents`, `rejectionReason`.
- `transfer.completed` notifica pagador e recebedor. `transfer.rejected` notifica só o pagador.
- Evento duplicado é barrado pela chave única (`event_id`, `account_id`).
- O evento é gravado na tabela `outbox_event`, na mesma transação da transferência, só quando ela é gravada: repetir a chave não gera outro evento.
- O publicador envia os pendentes em ordem, com o `payerAccountId` como chave, e só marca como enviado depois da confirmação do Kafka. Com o Kafka fora do ar, as transferências continuam e os eventos esperam.
- A entrega é "pelo menos uma vez"; quem garante uma notificação só é a chave única.
- O consumidor aceita só JSON dos dois tipos acima, com até 16 KB e todos os campos válidos. O que não passa é descartado, com um aviso no log sem o conteúdo da mensagem, e a fila continua. Falha temporária, como banco fora do ar, é tentada de novo, não descartada.
- Endereço do Kafka em `PAYFLOW_KAFKA_BOOTSTRAP_SERVERS` (padrão `localhost:9092`).
- O evento não leva nome nem documento do titular.

## Documento do titular

- Cifrado com AES-256-GCM, no formato `v1:` + Base64 de nonce (12 bytes aleatórios) e texto cifrado. Chave em `PAYFLOW_DATA_KEY`.
- `document_hash` é o HMAC-SHA256 do documento só com dígitos, com índice único. Chave em `PAYFLOW_HASH_KEY`, diferente da anterior.
- As duas chaves são 32 bytes em Base64. CPFs de exemplo são fictícios, com formato válido.

## Idioma e estilo

- Comentários, mensagens e documentação em português do Brasil; nomes em inglês.
- Comente o porquê, não o que a linha já diz.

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
| `GET /accounts` | lista as contas de clientes |
| `POST /accounts` | cria conta: `holderName`, `document` |
| `GET /accounts/{id}` | dados e saldo |
| `GET /accounts/{id}/statement?page=0&size=20` | extrato, do mais recente para o mais antigo |
| `POST /transfers` | transfere; cabeçalho `Idempotency-Key` obrigatório |
| `GET /accounts/{id}/notifications?page=0&size=20` | notificações, da mais recente para a mais antiga |

- Ids são UUID. `size` vai até 100. `Idempotency-Key` tem de 1 a 64 caracteres.
- Conta na resposta: `id`, `holderName`, `maskedDocument` (`***.456.789-**`), `balanceCents`.
- Corpo da transferência: `payerAccountId`, `payeeAccountId`, `amountCents`.
- Transferência na resposta: `id`, `payerAccountId`, `payeeAccountId`, `amountCents`, `status` (`COMPLETED` ou `REJECTED`), `rejectionReason`, `createdAt`.
- Item do extrato: `id`, `type` (`DEPOSIT` ou, a partir da Etapa 2, `TRANSFER`), `amountCents` com sinal (negativo saiu, positivo entrou), `createdAt`.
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

Rota inexistente (404), método (405), formato de resposta (406) e tipo de conteúdo (415) mantêm o próprio status, com `code` `INVALID_REQUEST`.

Transferência concluída devolve 201. Repetir a mesma chave com o mesmo corpo devolve a resposta original, seja ela concluída ou rejeitada, sem mover dinheiro de novo. A chave é única no sistema inteiro.

## Dinheiro e livro-razão

- Centavos em `long` e `BIGINT`. Nunca `double`, `float` nem reais na api.
- Todo movimento gera um débito e um crédito que somam zero.
- O saldo fica guardado na conta e muda na mesma transação dos lançamentos. Ele sempre é igual à soma dos lançamentos da conta.
- O depósito inicial sai de uma conta interna do sistema (`SYSTEM`). Só ela pode ficar negativa, e ela não aparece na api nem aceita transferências.
- Contas de clientes têm `CHECK` no banco impedindo saldo negativo.
- O bloqueio das duas contas é feito no `SELECT`, em ordem de id. O Hibernate gera `FOR NO KEY UPDATE`, variante do `FOR UPDATE` no PostgreSQL que também serializa as mudanças de saldo.

## Datas

- No banco e na api: UTC (`timestamptz`, `Instant`, ISO 8601 com `Z`).
- `America/Sao_Paulo` na exibição e, como única exceção, para definir onde começa o dia do limite diário.

## Eventos

- Tópico `payflow.transfers`. Tipos `transfer.completed` e `transfer.rejected`.
- JSON com `eventId`, `type`, `occurredAt`, `transferId`, `payerAccountId`, `payeeAccountId`, `amountCents`, `rejectionReason`.
- `transfer.completed` notifica pagador e recebedor. `transfer.rejected` notifica só o pagador.
- Evento duplicado é barrado pela chave única (`event_id`, `account_id`).

## Documento do titular

- Cifrado com AES-256-GCM, no formato `v1:` + Base64 de nonce (12 bytes aleatórios) e texto cifrado. Chave em `PAYFLOW_DATA_KEY`.
- `document_hash` é o HMAC-SHA256 do documento só com dígitos, com índice único. Chave em `PAYFLOW_HASH_KEY`, diferente da anterior.
- As duas chaves são 32 bytes em Base64. CPFs de exemplo são fictícios, com formato válido.

## Idioma e estilo

- Comentários, mensagens e documentação em português do Brasil; nomes em inglês.
- Comente o porquê, não o que a linha já diz.

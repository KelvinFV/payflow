---
name: etapa-pronta
description: Confere se uma etapa do payflow terminou, rodando testes, lint e auditoria e comparando com os critérios de aceite.
argument-hint: "[1-4]"
disable-model-invocation: true
---

# Conferir a etapa $ARGUMENTS

1. Se o argumento não for 1, 2, 3 ou 4, peça o número da etapa e pare.
2. Confira que nenhum outro agente está rodando a suíte da api.
3. Rode o que já existir. A api e o web não dependem um do outro, então podem rodar em paralelo:
   - em `api`: `./mvnw verify`
   - em `web`: `npm run lint`, `npm test` e `npm audit --audit-level=high`
4. Compare o resultado com os critérios da etapa, abaixo. Confira cada um de verdade; não presuma.
5. Responda com uma tabela (critério, situação, evidência) e, no fim, "Etapa pronta" ou a lista do que falta e de qual agente é cada item.

Não corrija nada durante a conferência e não rode git além de `git status` e `git diff`.

## Etapa 1: contas e livro-razão
- A api sobe com o compose e a conexão usa TLS (`select ssl from pg_stat_ssl` no contêiner do banco).
- Uma conexão sem TLS é recusada.
- O Swagger abre.
- Nenhuma resposta mostra o documento inteiro, e a coluna no banco está cifrada.
- Os testes passam.

## Etapa 2: transferências
- Os testes de limites, idempotência e chave reutilizada com corpo diferente passam.
- Com 50 transferências simultâneas, a soma dos saldos não muda e nenhum fica negativo.
- O money-reviewer não aponta nada grave, e o security-reviewer, nada de risco alto.

## Etapa 3: eventos
- O evento chega ao consumidor, o duplicado gera uma notificação só e a mensagem malformada não trava o consumidor.
- O money-reviewer não aponta nada grave, e o security-reviewer, nada de risco alto.

## Etapa 4: front e entrega
- `docker compose up` sobe tudo.
- O fluxo "escolher conta, transferir e ver no extrato e nas notificações" funciona no navegador.
- Os testes da api e do web passam, e o `npm audit` não aponta vulnerabilidade alta.
- A revisão final do security-reviewer não aponta nada de risco alto.
